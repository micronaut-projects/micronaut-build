/*
 * Copyright 2003-2026 the original author or authors.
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
package io.micronaut.build.scala;

import io.micronaut.build.MicronautBuildExtension;
import io.micronaut.build.MicronautBuildExtensionPlugin;
import io.micronaut.build.utils.VersionHandling;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.attributes.Bundling;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.scala.ScalaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.scala.ScalaCompile;

import java.util.ArrayList;
import java.util.List;

/**
 * Compiles Scala sources with the Micronaut Scala compiler plugin. It is typically applied to a
 * {@code test-suite-scala} project, so that the user guide can include Scala snippets next to the ones in the
 * other languages.
 * <p>
 * The plugin applies Gradle's {@code scala} plugin, and adds the Scala library, the Micronaut Scala compiler
 * plugin and its runtime support.
 */
public class MicronautScalaPlugin implements Plugin<Project> {
    public static final String SCALA_EXTENSION_NAME = "scala";

    private static final String PROCESSORS = "scalaAnnotationProcessor";
    private static final String GLOBAL_BOMS = "globalBoms";
    private static final String PROCESSOR_CLASSPATH = "scalaProcessorClasspath";
    private static final String MICRONAUT_SCALA_GROUP = "io.micronaut.scala";
    /**
     * The compiler plugin reads the annotation processing API of the JDK, which isn't among the modules the
     * compiler process resolves by default.
     */
    private static final String ADD_JAVA_COMPILER_MODULE = "--add-modules=java.compiler";

    /**
     * The names Scala 3 has for the option which selects the Java release.
     */
    private static final List<String> RELEASE_OPTIONS = List.of("-release", "--release", "-java-output-version", "--java-output-version");

    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("scala");
        project.getPluginManager().apply(MicronautBuildExtensionPlugin.class);
        var micronautBuild = project.getExtensions().getByType(MicronautBuildExtension.class);
        var extension = createExtension(project, micronautBuild);
        // A build may also set the version in Gradle's own extension, so the dependencies use the version from there:
        // the compiler plugin has to be the one for the compiler which Gradle selects.
        var scalaVersion = project.getExtensions().getByType(ScalaPluginExtension.class).getScalaVersion();
        scalaVersion.convention(extension.getScalaVersion());
        addDependencies(project, scalaVersion, extension);
        configureProcessorClasspaths(project);
        configureCompileTasks(project, micronautBuild);
    }

    private static MicronautScalaExtension createExtension(Project project, MicronautBuildExtension micronautBuild) {
        var extension = ((ExtensionAware) micronautBuild).getExtensions().create(SCALA_EXTENSION_NAME, MicronautScalaExtension.class);
        extension.getScalaVersion().convention(nonBlank(VersionHandling.versionProviderOrDefault(project, "scala", "")));
        extension.getMicronautScalaVersion().convention(VersionHandling.versionProviderOrDefault(project, "micronaut-scala", ""));
        return extension;
    }

    private static Provider<String> nonBlank(Provider<String> version) {
        return version.map(value -> value.isBlank() ? null : value);
    }

    private static void addDependencies(Project project, Provider<String> scalaVersion, MicronautScalaExtension extension) {
        var micronautScalaVersion = nonBlank(extension.getMicronautScalaVersion());
        addDependency(project, "implementation",
            scalaVersion.map(scala -> "org.scala-lang:scala3-library_3:" + scala));
        addDependency(project, "scalaCompilerPlugins",
            micronautScalaVersion.zip(scalaVersion, (version, scala) ->
                MICRONAUT_SCALA_GROUP + ":micronaut-inject-scala_" + scala + ":" + version));
        addDependency(project, "runtimeOnly",
            micronautScalaVersion.map(version -> MICRONAUT_SCALA_GROUP + ":micronaut-runtime-scala:" + version));
    }

    private static void addDependency(Project project, String configuration, Provider<String> notation) {
        project.getConfigurations().named(configuration, conf ->
            conf.getDependencies().addAllLater(notation
                .map(value -> List.<Dependency>of(project.getDependencies().create(value)))
                .orElse(List.of()))
        );
    }

    /**
     * The compiler plugin loads the type element visitors of annotation processors from the classpath of the Scala
     * compiler. They need their runtime dependencies there, and are found through {@code META-INF/services}, which
     * only the jar of a project has, not its classes directory. A visitor which can't be loaded is skipped without an
     * error. The processors have a configuration of their own, so that the runtime dependencies of the libraries on
     * the compile classpath stay hidden from Scala sources, as they are from Java sources.
     *
     * @param project the project
     */
    private static void configureProcessorClasspaths(Project project) {
        var objects = project.getObjects();
        project.getExtensions().getByType(SourceSetContainer.class).configureEach(sourceSet -> {
            var compileClasspath = project.getConfigurations().named(sourceSet.getCompileClasspathConfigurationName());
            var processors = project.getConfigurations().create(sourceSet.getTaskName(null, PROCESSORS), conf -> {
                conf.setDescription("The annotation processors whose type element visitors process the " + sourceSet.getName() + " Scala sources.");
                conf.setCanBeConsumed(false);
                conf.setCanBeResolved(false);
            });
            // The versions of the Micronaut BOM, as for the annotation processors of Java sources
            project.getConfigurations().matching(conf -> conf.getName().equals(GLOBAL_BOMS)).all(processors::extendsFrom);
            var processorClasspath = project.getConfigurations().register(sourceSet.getTaskName(null, PROCESSOR_CLASSPATH), conf -> {
                conf.setDescription("The runtime jars of the annotation processors of the " + sourceSet.getName() + " Scala sources.");
                conf.setCanBeConsumed(false);
                conf.setCanBeResolved(true);
                conf.extendsFrom(processors);
                conf.shouldResolveConsistentlyWith(compileClasspath.get());
                conf.attributes(attributes -> {
                    attributes.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY));
                    attributes.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_RUNTIME));
                    attributes.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, LibraryElements.JAR));
                    attributes.attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.class, Bundling.EXTERNAL));
                });
            });
            // The classpath which Gradle gives the task also has the Java classes of the same source set.
            project.getTasks().named(sourceSet.getCompileTaskName("scala"), ScalaCompile.class, task ->
                task.setClasspath(project.files(task.getClasspath(), processorClasspath)));
        });
    }

    private static void configureCompileTasks(Project project, MicronautBuildExtension micronautBuild) {
        // The arguments of the Scala compiler are not lazy, so the release is read once the build script, which may
        // change it for the build or for a task, has been evaluated.
        project.afterEvaluate(unused -> project.getTasks().withType(ScalaCompile.class).configureEach(task -> {
            var release = task.getOptions().getRelease();
            release.convention(micronautBuild.getJavaVersion());
            var options = task.getScalaCompileOptions();
            // Gradle doesn't pass the release option above to the Scala compiler. Unless the arguments have a
            // release, it selects a target version itself, which can be one Scala 3 no longer supports.
            if (!hasRelease(options.getAdditionalParameters())) {
                options.setAdditionalParameters(append(options.getAdditionalParameters(), "-release:" + release.get()));
            }
            var forkOptions = options.getForkOptions();
            forkOptions.setJvmArgs(append(forkOptions.getJvmArgs(), ADD_JAVA_COMPILER_MODULE));
        }));
    }

    private static boolean hasRelease(List<String> arguments) {
        return arguments != null && arguments.stream().anyMatch(argument ->
            RELEASE_OPTIONS.stream().anyMatch(option -> argument.equals(option) || argument.startsWith(option + ":")));
    }

    private static List<String> append(List<String> arguments, String argument) {
        var result = new ArrayList<String>();
        if (arguments != null) {
            result.addAll(arguments);
        }
        result.add(argument);
        return result;
    }
}
