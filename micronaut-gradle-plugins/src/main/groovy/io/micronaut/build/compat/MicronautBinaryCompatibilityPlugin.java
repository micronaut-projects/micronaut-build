/*
 * Copyright 2003-2021 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.build.compat;

import io.micronaut.build.MicronautBuildExtension;
import io.micronaut.build.MicronautBuildExtensionPlugin;
import io.micronaut.build.MicronautBuildSettingsPlugin;
import io.micronaut.build.MicronautPublishingPlugin;
import io.micronaut.build.internal.MavenCentralMirror;
import io.micronaut.build.pom.MicronautBomExtension;
import io.micronaut.build.utils.ExternalURLService;
import me.champeau.gradle.japicmp.JapicmpTask;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.attributes.AttributeCompatibilityRule;
import org.gradle.api.attributes.AttributeDisambiguationRule;
import org.gradle.api.attributes.Bundling;
import org.gradle.api.attributes.CompatibilityCheckDetails;
import org.gradle.api.attributes.MultipleCandidatesDetails;
import org.gradle.api.attributes.Usage;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.java.TargetJvmEnvironment;
import org.gradle.api.internal.project.ProjectInternal;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.catalog.internal.TomlFileGenerator;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static io.micronaut.build.MicronautPlugin.moduleNameOf;

/**
 * A plugin which sets up binary compatibility reports for Micronaut
 * modules.
 */
public class MicronautBinaryCompatibilityPlugin implements Plugin<Project> {
    static final String MAVEN_CENTRAL_URL = "https://repo1.maven.org/maven2";

    @Override
    public void apply(Project project) {
        project.getPlugins().apply(MicronautBuildExtensionPlugin.class);
        MicronautBuildExtension extension = project.getExtensions().getByType(MicronautBuildExtension.class);
        BinaryCompatibibilityExtension binaryCompatibility = ((ExtensionAware) extension).getExtensions().create(
            BinaryCompatibibilityExtension.class,
            "binaryCompatibility",
            AbstractBinaryCompatibilityExtension.class,
            project.getProviders().provider(() -> String.valueOf(project.getVersion()))
        );
        binaryCompatibility.getAcceptedRegressionsFile().convention(
            project.getRootProject().getLayout().getProjectDirectory().file("config/accepted-api-changes.json")
        );
        project.getPlugins().withType(MicronautPublishingPlugin.class, unused -> {
            TaskContainer tasks = project.getTasks();
            ProviderFactory providers = project.getProviders();
            // We use the root project configurations here because of this issue:
            // https://discuss.gradle.org/t/is-the-default-configuration-leaking-into-independent-configurations/2088/6
            // but we'll have to find a better solution which doesn't reach into other project's state
            project.getPluginManager().withPlugin("java-library", alsoUnused -> {
                TaskProvider<FindBaselineTask> baselineTask = registerFindBaselineTask(project, binaryCompatibility, tasks, providers);
                Provider<String> baseline = createBaselineProvider(binaryCompatibility, providers, baselineTask);
                String groupAndArtifact = findGroupOf(project) + ":" + moduleNameOf(project.getName());
                Configuration oldClasspath = createDetachedConfigurationWithWorkaroundGradleResolutionError(project);
                Configuration oldJar = createDetachedConfigurationWithWorkaroundGradleResolutionError(project);
                oldClasspath.getDependencies().addLater(baseline.map(version -> project.getDependencies().create(groupAndArtifact + ":" + version)));
                oldJar.getDependencies().addLater(baseline.map(version -> project.getDependencies().create(groupAndArtifact + ":" + version + "@jar")));
                TaskProvider<JapicmpTask> japicmpTask = tasks.register("japiCmp", JapicmpTask.class, task -> {
                    task.onlyIf(t -> binaryCompatibility.getEnabled().getOrElse(true));
                    task.dependsOn(baselineTask);
                    task.getNewClasspath().from(project.getConfigurations().getByName("runtimeClasspath"));
                    // The baseline dependency is only realized once findBaseline has written
                    // the version: realized while the task graph is built, as plain configurations
                    // would be, it is silently dropped in a fresh checkout
                    task.getOldClasspath().from(baselineTask.map(findBaseline -> oldClasspath));
                    task.getOldArchives().from(baselineTask.map(findBaseline -> oldJar));
                    task.richReport(report -> {
                        report.getReportName().set("binary-compatibility-" + project.getName() + ".html");
                        report.getTitle().set(baseline.map(version -> "Binary compatibility report for Micronaut " + project.getName() + " " + project.getVersion() + " against " + version));
                        report.getAddDefaultRules().set(true);
                        report.addViolationTransformer(InternalMicronautTypeRule.class);
                        report.addViolationTransformer(JavaBridgeAndSyntheticRule.class);
                        report.addRule(InternalAnnotationCollectorRule.class);
                        report.addPostProcessRule(InternalAnnotationPostProcessRule.class);
                    });
                    task.getIgnoreMissingClasses().set(true);
                    task.doFirst("checkBaselineResolved", t -> {
                        if (((JapicmpTask) t).getOldArchives().isEmpty()) {
                            throw new GradleException("No baseline was resolved for " + groupAndArtifact
                                + ", so there is nothing to compare against. With the configuration cache the baseline is resolved before findBaseline runs: run the build again now that it has.");
                        }
                    });
                });
                tasks.named("check").configure(task -> task.dependsOn(japicmpTask));
                project.afterEvaluate(p -> {
                    Task jar = tasks.findByName("shadowJar");
                    if (jar == null) {
                        jar = tasks.getByName("jar");
                    }
                    Task effectiveJar = jar;
                    japicmpTask.configure(task -> {
                        // Later afterEvaluate callbacks can still configure a baseline. Defer the check,
                        // using a provider so the cached predicate does not retain task-model access.
                        Provider<Boolean> shouldCompare = providers.provider(() ->
                            baselineTask.get().getEnabled() || binaryCompatibility.getBaselineVersion().isPresent()
                        );
                        task.onlyIf("findBaseline is enabled or a baseline version is set", t -> shouldCompare.get());
                        File changesFile = binaryCompatibility.getAcceptedRegressionsFile().get().getAsFile();
                        String changes = "";
                        if (changesFile.exists()) {
                            task.getInputs().file(changesFile).withPropertyName("accepted-api-changes").withPathSensitivity(PathSensitivity.NONE).optional(true);
                            changes = providers.fileContents(binaryCompatibility.getAcceptedRegressionsFile()).getAsText().get();
                        }
                        task.getNewArchives().from(effectiveJar);
                        Map<String, String> params = Collections.singletonMap(AcceptedApiChangesRule.CHANGES, changes);
                        task.richReport(report ->
                            report.addViolationTransformer(AcceptedApiChangesRule.class, params)
                        );
                    });
                });
            });
            project.getPluginManager().withPlugin("io.micronaut.build.internal.bom", alsoUnused -> {
                TaskProvider<FindBaselineTask> baselineTask = registerFindBaselineTask(project, binaryCompatibility, tasks, providers);
                Provider<String> baseline = createBaselineProvider(binaryCompatibility, providers, baselineTask);
                Configuration baselineConfig = createVersionCatalogResolutionConfiguration(project);
                baselineConfig.getDependencies().addLater(baseline.map(version -> project.getDependencies().create(findGroupOf(project) + ":" + moduleNameOf(project.getName()) + ":" + version + "@toml")));
                TaskProvider<VersionCatalogCompatibilityCheck> compatibilityCheckTaskProvider = tasks.register("checkVersionCatalogCompatibility", VersionCatalogCompatibilityCheck.class, task -> {
                    task.onlyIf(t -> binaryCompatibility.getEnabled().getOrElse(true));
                    if (binaryCompatibility.getBaselineVersion().isPresent()) {
                        task.getBaseline().fileProvider(providers.provider(baselineConfig::getSingleFile));
                    } else {
                        task.getBaseline().fileProvider(baselineTask.map(b -> baselineConfig.getSingleFile()));
                    }
                    task.getCurrent().convention(tasks.named("generateCatalogAsToml", TomlFileGenerator.class).flatMap(TomlFileGenerator::getOutputFile));
                    task.getReportFile().convention(project.getLayout().getBuildDirectory().file("reports/version-catalog-compatibility.txt"));
                    MicronautBomExtension bomExtension = project.getExtensions().findByType(MicronautBomExtension.class);
                    task.getAcceptedVersionRegressions().convention(bomExtension.getSuppressions().getAcceptedVersionRegressions());
                    task.getAcceptedLibraryRegressions().convention(bomExtension.getSuppressions().getAcceptedLibraryRegressions());
                });
                tasks.named("check").configure(task -> task.dependsOn(compatibilityCheckTaskProvider));

            });
        });
    }

    /**
     * This makes use of an internal Gradle API, to workaround the fact that when we use
     * a detached configuration, the root of the dependency graph is the current project,
     * which makes it impossble to resolve a previous version of the same project.
     * @param project the current project
     * @return a detached configuration which is isolated from the current project
     */
    private static Configuration createDetachedConfigurationWithWorkaroundGradleResolutionError(Project project) {
        var detachedResolver = ((ProjectInternal) project).newDetachedResolver();
        // the detached resolver has its own attributes schema, without the JVM ecosystem's rules: like a Java
        // project, accept a dependency that only publishes a shaded or embedded runtime (such as the Gradle
        // Tooling API) when an external one is requested
        detachedResolver.getDependencies().getAttributesSchema().attribute(Bundling.BUNDLING_ATTRIBUTE, bundling -> {
            bundling.getCompatibilityRules().add(BundlingCompatibilityRule.class);
            bundling.getDisambiguationRules().add(BundlingDisambiguationRule.class);
        });
        Configuration configuration = detachedResolver.getConfigurations().detachedConfiguration();
        copyRepositoriesBeforeResolution(project, detachedResolver, configuration);
        configuration.setCanBeConsumed(false);
        configuration.setCanBeResolved(true);
        configuration.getAttributes().attribute(
                Bundling.BUNDLING_ATTRIBUTE,
                project.getObjects().named(Bundling.class, Bundling.EXTERNAL)
        );
        configuration.getAttributes().attribute(
                Usage.USAGE_ATTRIBUTE,
                project.getObjects().named(Usage.class, Usage.JAVA_RUNTIME)
        );
        configuration.getAttributes().attribute(
                Category.CATEGORY_ATTRIBUTE,
                project.getObjects().named(Category.class, Category.LIBRARY)
        );
        configuration.getAttributes().attribute(
                LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                project.getObjects().named(LibraryElements.class, LibraryElements.JAR)
        );
        configuration.getAttributes().attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                project.getObjects().named(TargetJvmEnvironment.class, TargetJvmEnvironment.STANDARD_JVM)
        );
        return configuration;
    }

    /**
     * Gives the detached resolver the effective repositories right before the configuration resolves: a build may
     * declare, remove or replace repositories after applying the plugin, even in an {@code afterEvaluate} callback,
     * and the baseline's own dependencies can live there. Copied in order, so they are searched as the project's are.
     */
    private static void copyRepositoriesBeforeResolution(Project project, ProjectInternal.DetachedResolver detachedResolver,
                                                         Configuration configuration) {
        configuration.getIncoming().beforeResolve(dependencies -> {
            detachedResolver.getRepositories().clear();
            detachedResolver.getRepositories().addAll(MicronautBuildSettingsPlugin.effectiveRepositories(project));
        });
    }

    private static Configuration createVersionCatalogResolutionConfiguration(Project project) {
        var detachedResolver = ((ProjectInternal) project).newDetachedResolver();
        Configuration configuration = detachedResolver.getConfigurations().detachedConfiguration();
        copyRepositoriesBeforeResolution(project, detachedResolver, configuration);
        configuration.setCanBeConsumed(false);
        configuration.setCanBeResolved(true);
        configuration.getAttributes().attribute(
                Category.CATEGORY_ATTRIBUTE,
                project.getObjects().named(Category.class, "platform")
        );
        configuration.getAttributes().attribute(
                Usage.USAGE_ATTRIBUTE,
                project.getObjects().named(Usage.class, "version-catalog")
        );
        return configuration;
    }

    private static String findGroupOf(Project project) {
        ProviderFactory providers = project.getProviders();
        return providers.gradleProperty("projectGroupId").orElse(providers.gradleProperty("projectGroup")).getOrElse(project.getGroup().toString());
    }

    private Provider<String> createBaselineProvider(BinaryCompatibibilityExtension binaryCompatibility, ProviderFactory providers, TaskProvider<FindBaselineTask> baselineTask) {
        return binaryCompatibility.getBaselineVersion().orElse(
            providers.fileContents(baselineTask.flatMap(FindBaselineTask::getPreviousVersion))
                .getAsText().map(MicronautBinaryCompatibilityPlugin::readBaseline)
        );
    }

    private TaskProvider<FindBaselineTask> registerFindBaselineTask(Project project, BinaryCompatibibilityExtension binaryCompatibility, TaskContainer tasks, ProviderFactory providers) {
        Provider<ExternalURLService> downloader = ExternalURLService.registerOn(project);
        return tasks.register("findBaseline", FindBaselineTask.class, task -> {
            task.onlyIf(t ->
                binaryCompatibility.getEnabled().getOrElse(true) &&
                !binaryCompatibility.getBaselineVersion().isPresent()
            );
            task.usesService(downloader);
            task.getDownloader().set(downloader);
            task.getMaxAttempts().convention(providers.gradleProperty("micronaut.build.findBaseline.maxAttempts").map(Integer::parseInt).orElse(FindBaselineTask.DEFAULT_MAX_ATTEMPTS));
            configureRepositories(task, project, MavenCentralMirror.url(providers));
            task.getGroupId().convention(providers.provider(() -> project.getGroup().toString()));
            task.getArtifactId().convention(providers.provider(() -> artifactIdOf(project)));
            task.getCurrentVersion().convention(providers.provider(() -> project.getVersion().toString()));
            task.getPreviousVersion().convention(project.getLayout().getBuildDirectory().file("baseline.txt"));
        });
    }

    /**
     * Looks the baseline up in the mirror the shared settings declare. The mirror receives new releases hours after
     * Maven Central, so a module or a preceding patch release missing from it is looked up in Maven Central.
     * A build which sets another base repository gets no fallback.
     */
    static void configureRepositories(FindBaselineTask task, Project project, String mirrorUrl) {
        if (mirrorUrl.isBlank()) {
            task.getBaseRepository().convention(MAVEN_CENTRAL_URL);
            return;
        }
        // like the settings plugin, accept a mirror relative to the root directory
        String mirror = project.getRootProject().uri(mirrorUrl).toString();
        task.getBaseRepository().convention(mirror);
        task.getFallbackRepository().convention(
            task.getBaseRepository().map(repository -> repository.equals(mirror) ? MAVEN_CENTRAL_URL : null)
        );
    }

    private static String readBaseline(String baselineText) {
        List<String> lines = Arrays.asList(baselineText.split("[\\r\\n]+"));
        if (!lines.isEmpty()) {
            String baseline = lines.get(0);
            return baseline;
        }
        return "+";
    }

    private static String artifactIdOf(Project project) {
        String name = project.getName();
        if (name.startsWith("micronaut-")) {
            return name;
        }
        return "micronaut-" + name;
    }

    /**
     * The JVM ecosystem's bundling compatibility: a consumer that asks for external dependencies also accepts a
     * component published only with its dependencies embedded or shaded. Public since 8.2.7.
     */
    public static class BundlingCompatibilityRule implements AttributeCompatibilityRule<Bundling> {
        @Override
        public void execute(CompatibilityCheckDetails<Bundling> details) {
            Bundling consumer = details.getConsumerValue();
            Bundling producer = details.getProducerValue();
            if (consumer != null && producer != null && Bundling.EXTERNAL.equals(consumer.getName())
                && (Bundling.EMBEDDED.equals(producer.getName()) || Bundling.SHADOWED.equals(producer.getName()))) {
                details.compatible();
            }
        }
    }

    /**
     * The JVM ecosystem's bundling preference when several variants are compatible: the requested bundling,
     * then external, then embedded, so a component published both embedded and shaded is not ambiguous.
     * Not API: Gradle instantiates it.
     */
    static class BundlingDisambiguationRule implements AttributeDisambiguationRule<Bundling> {
        @Override
        public void execute(MultipleCandidatesDetails<Bundling> details) {
            Bundling consumer = details.getConsumerValue();
            for (String preferred : new String[] {consumer == null ? null : consumer.getName(), Bundling.EXTERNAL, Bundling.EMBEDDED}) {
                if (preferred == null) {
                    continue;
                }
                for (Bundling candidate : details.getCandidateValues()) {
                    if (preferred.equals(candidate.getName())) {
                        details.closestMatch(candidate);
                        return;
                    }
                }
            }
        }
    }
}
