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
package io.micronaut.build.typescript;

import io.micronaut.build.C2TestJitArgumentProvider;
import io.micronaut.build.MicronautBuildExtension;
import io.micronaut.build.MicronautBuildExtensionPlugin;
import io.micronaut.build.MicronautBuildJavaBasePlugin;
import io.micronaut.build.utils.DefaultVersions;
import io.micronaut.build.utils.VersionHandling;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.Dependency;
import org.gradle.api.attributes.Attribute;
import org.gradle.api.attributes.AttributeContainer;
import org.gradle.api.attributes.Category;
import org.gradle.api.attributes.LibraryElements;
import org.gradle.api.attributes.Usage;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;
import org.gradle.api.tasks.testing.Test;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;

import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Adds TypeScript support to a project: every source set gets a {@code src/<sourceSet>/typescript} directory, whose
 * sources the TypeScript compiler of Micronaut compiles into the output of the source set.
 * <p>
 * That compiler, {@code io.micronaut:micronaut-inject-typescript}, is resolved from the {@code typescriptCompiler}
 * configuration, which also takes the annotation processors the sources need. It drives the native TypeScript
 * compiler, an npm package. The {@code micronaut.typescript.provision} Gradle property has the build install that one
 * and the npm packages of the tests, without Node.js or npm, as the lock the compiler carries pins them by hash (see
 * {@link ProvisionTypeScriptTools}). Without the property, and without a compiler that is named otherwise (see
 * {@link MicronautTypeScriptExtension#getTsc()}), the sources are not compiled and the tests of the project are
 * skipped.
 * <p>
 * The "TypeScript CI" workflow runs the root {@code typescriptCheck} task, which aggregates the {@code check} tasks of
 * every project applying this plugin.
 */
public class MicronautTypeScriptPlugin implements Plugin<Project> {
    public static final String COMPILER_CONFIGURATION = "typescriptCompiler";
    public static final String COMPILER_CLASSPATH_CONFIGURATION = "typescriptCompilerClasspath";
    public static final String EXTENSION_NAME = "typescript";
    public static final String SOURCE_DIRECTORY_SET_NAME = "typescript";
    public static final String PROVISION_TASK_NAME = "provisionTypeScriptTools";
    public static final String REQUIRE_TOOLS_TASK_NAME = "requireTypeScriptTools";
    public static final String PACKAGE_NPM_MODULES_TASK_NAME = "packageNpmModules";
    /**
     * Root project task which runs the {@code check} task of every project applying this plugin, the entry point of
     * the "TypeScript CI" workflow.
     */
    public static final String CHECK_TASK_NAME = "typescriptCheck";
    /**
     * Gradle property that has the build install the native compiler and the npm packages of the tests.
     */
    public static final String PROVISION_PROPERTY = "micronaut.typescript.provision";
    public static final String TSC_PROPERTY = "micronaut.typescript.tsc";
    public static final String TSC_VARIABLE = "MICRONAUT_TYPESCRIPT_TSC";
    public static final String NODE_MODULES_PROPERTY = "micronaut.typescript.node-modules";
    /**
     * Gradle property with the address of the registry the packages are downloaded from.
     */
    public static final String REGISTRY_PROPERTY = "micronaut.typescript.registry";

    private static final String NODE_MODULES = "typescript-tools/node_modules";
    private static final String TOOLS_REASON = "a TypeScript compiler is named or installed (-P" + PROVISION_PROPERTY + ")";

    @Override
    public void apply(Project project) {
        // the compiler writes Java types for the TypeScript ones
        project.getPluginManager().apply("java");
        project.getPluginManager().apply(MicronautBuildExtensionPlugin.class);
        var extension = createExtension(project);
        var compilerClasspath = createCompilerConfigurations(project, extension);
        configureTools(project, extension, compilerClasspath);
        var sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
        sourceSets.all(sourceSet -> configureSourceSet(project, extension, compilerClasspath, sourceSets, sourceSet));
        configureNpmModules(project, extension, compilerClasspath);
        configureTestTasks(project, extension);
        registerCheckTask(project, extension);
    }

    private static MicronautTypeScriptExtension createExtension(Project project) {
        var micronautBuild = project.getExtensions().getByType(MicronautBuildExtension.class);
        var extension = ((ExtensionAware) micronautBuild).getExtensions().create(EXTENSION_NAME, MicronautTypeScriptExtension.class);
        extension.getCompilerVersion().convention(VersionHandling.versionProviderOrDefault(project, "micronaut", ""));
        extension.getSerdeVersion().convention(VersionHandling.versionProviderOrDefault(project, "micronaut-serde", DefaultVersions.MICRONAUT_SERDE_VERSION));
        extension.getNpmModules().convention(List.of("vitest"));
        return extension;
    }

    /**
     * Creates the configuration that declares the compiler and the processors, and the one that resolves them.
     */
    private static Configuration createCompilerConfigurations(Project project, MicronautTypeScriptExtension extension) {
        var compiler = project.getConfigurations().create(COMPILER_CONFIGURATION, conf -> {
            conf.setDescription("The TypeScript compiler of Micronaut and the annotation processors of the TypeScript sources");
            conf.setCanBeConsumed(false);
            conf.setCanBeResolved(false);
            conf.getDependencies().addAllLater(dependency(project, "io.micronaut:micronaut-inject-typescript", extension.getCompilerVersion()));
            conf.getDependencies().addAllLater(dependency(project, "io.micronaut.serde:micronaut-serde-jackson", extension.getSerdeVersion()));
        });
        return project.getConfigurations().create(COMPILER_CLASSPATH_CONFIGURATION, conf -> {
            conf.setDescription("Class path of the TypeScript compiler of Micronaut");
            conf.setCanBeResolved(true);
            conf.setCanBeConsumed(false);
            conf.extendsFrom(compiler);
            conf.attributes(attrs -> {
                var objects = project.getObjects();
                attrs.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.class, LibraryElements.JAR));
                attrs.attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.class, Category.LIBRARY));
                attrs.attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.class, Usage.JAVA_RUNTIME));
            });
        });
    }

    private static Provider<List<Dependency>> dependency(Project project, String module, Provider<String> version) {
        return version.orElse("").map(value -> value.isBlank()
            ? List.of()
            : List.of(project.getDependencies().create(module + ":" + value)));
    }

    /**
     * Registers the task that installs the tools, and says where the tools are: where a property names them, or
     * where the task installs them if the build is asked to.
     */
    private static void configureTools(Project project, MicronautTypeScriptExtension extension, Configuration compilerClasspath) {
        ProviderFactory providers = project.getProviders();
        var tarballs = project.getObjects().directoryProperty()
            .fileValue(project.getGradle().getGradleUserHomeDir()).dir("caches/micronaut-typescript/tarballs");
        TaskProvider<ProvisionTypeScriptTools> provision = project.getTasks().register(PROVISION_TASK_NAME, ProvisionTypeScriptTools.class, task -> {
            task.setGroup("build setup");
            task.setDescription("Installs the native TypeScript compiler and the npm packages of the tests, as a package-lock.json pins them.");
            // the platform is looked for as the task asks for it, and not as the build is configured
            Provider<NpmPlatform> host = providers.provider(NpmPlatform::host);
            task.getOs().convention(host.map(NpmPlatform::os));
            task.getCpu().convention(host.map(NpmPlatform::cpu));
            task.getLibc().convention(host.map(NpmPlatform::libc));
            task.getLockFile().convention(extension.getLockFile());
            task.getCompilerClasspath().from(compilerClasspath);
            task.getRegistry().convention(providers.gradleProperty(REGISTRY_PROPERTY).orElse(NpmLock.REGISTRY));
            task.getOffline().convention(project.getGradle().getStartParameter().isOffline());
            task.getTarballs().convention(tarballs);
            task.getNodeModules().convention(project.getLayout().getBuildDirectory().dir(NODE_MODULES));
        });
        Provider<String> tsc = providers.gradleProperty(TSC_PROPERTY).orElse(providers.environmentVariable(TSC_VARIABLE));
        Provider<String> nodeModules = providers.gradleProperty(NODE_MODULES_PROPERTY);
        if (providers.gradleProperty(PROVISION_PROPERTY).map(value -> !value.equals("false")).getOrElse(false)) {
            // Paths, which are known before the task has run. What reads the tools depends on the task.
            var installed = project.getLayout().getBuildDirectory().dir(NODE_MODULES);
            project.getTasks().withType(AbstractTypeScriptTask.class).configureEach(task -> task.dependsOn(provision));
            tsc = tsc.orElse(installed.map(dir -> dir.file(NpmPlatform.host().compilerExecutable()).getAsFile().getPath()));
            nodeModules = nodeModules.orElse(installed.map(dir -> dir.getAsFile().getPath()));
        }
        extension.getTsc().convention(tsc);
        extension.getNodeModules().convention(nodeModules);
    }

    private static void configureSourceSet(Project project,
                                           MicronautTypeScriptExtension extension,
                                           Configuration compilerClasspath,
                                           SourceSetContainer sourceSets,
                                           SourceSet sourceSet) {
        String name = sourceSet.getName();
        SourceDirectorySet sources = project.getObjects().sourceDirectorySet(SOURCE_DIRECTORY_SET_NAME, name + " TypeScript sources");
        sources.srcDir("src/" + name + "/typescript");
        sources.getFilter().include("**/*.ts");
        sourceSet.getExtensions().add(SourceDirectorySet.class, SOURCE_DIRECTORY_SET_NAME, sources);
        var compileClasspath = createCompileClasspath(project, sourceSet);
        var buildDirectory = project.getLayout().getBuildDirectory();
        var compile = project.getTasks().register(sourceSet.getCompileTaskName("typeScript"), TypeScriptCompile.class, task -> {
            task.setGroup("build");
            task.setDescription("Compiles the " + name + " TypeScript sources.");
            configureTool(project, extension, compilerClasspath, task);
            var tsc = extension.getTsc();
            task.onlyIf(TOOLS_REASON, unused -> tsc.isPresent());
            task.getSource().from(sources);
            task.getSourceRoots().from(sources.getSourceDirectories());
            task.getTsc().convention(tsc);
            task.getCompilerArgs().addAll(extension.getCompilerArgs());
            task.getClasspath().from(compileClasspath);
            // the Java classes of the source set are compiled first, and the sources may use them
            task.getClasspath().from(sourceSet.getJava().getClassesDirectory());
            if (!SourceSet.MAIN_SOURCE_SET_NAME.equals(name)) {
                // The tests import from the TypeScript sources of the application, of which the output keeps what a
                // later compilation needs. They are compiled against its jar, as against the one of a library.
                task.getClasspath().from(project.getTasks().named(JavaPlugin.JAR_TASK_NAME, Jar.class).flatMap(Jar::getArchiveFile));
            }
            task.getDestinationDir().convention(buildDirectory.dir("classes/typescript/" + name));
            task.getWorkDir().convention(buildDirectory.dir("typescript/" + name));
        });
        project.getTasks().named(sourceSet.getClassesTaskName(), task -> task.dependsOn(compile));
        // Among the classes of the source set, so that a test written in TypeScript is found as one written in Java
        // is. Where the task is skipped, what an earlier build with a compiler wrote is no part of this one.
        if (sourceSet.getOutput().getClassesDirs() instanceof ConfigurableFileCollection classesDirs) {
            var tsc = extension.getTsc();
            classesDirs.from(outputWhere(project, compile, TypeScriptCompile::getDestinationDir, tsc::isPresent));
        } else {
            throw new IllegalStateException("Unexpected type of the class directories: " + sourceSet.getOutput().getClassesDirs().getClass());
        }
    }

    /**
     * Creates the class path the sources of a source set are compiled against. It has the dependencies and the
     * attributes of the compile class path of the source set, but takes jars: Gradle resolves another project of a
     * compile class path to its directories of classes, which lack the {@code META-INF/services} files that name the
     * annotation mappers and visitors of the project.
     */
    private static Configuration createCompileClasspath(Project project, SourceSet sourceSet) {
        var compileClasspath = project.getConfigurations().getByName(sourceSet.getCompileClasspathConfigurationName());
        return project.getConfigurations().create(compileClasspathName(sourceSet.getName()), conf -> {
            conf.setDescription("Compile class path of the " + sourceSet.getName() + " TypeScript sources.");
            conf.setCanBeResolved(true);
            conf.setCanBeConsumed(false);
            conf.extendsFrom(compileClasspath);
            conf.attributes(attrs -> {
                var compileAttributes = compileClasspath.getAttributes();
                for (Attribute<?> attribute : compileAttributes.keySet()) {
                    copyAttribute(attrs, compileAttributes, attribute, project);
                }
                attrs.attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                    project.getObjects().named(LibraryElements.class, LibraryElements.JAR));
            });
        });
    }

    // the value is read as the target is resolved: the Java plugin works some of them out late
    private static <T> void copyAttribute(AttributeContainer target, AttributeContainer source, Attribute<T> attribute, Project project) {
        target.attributeProvider(attribute, project.provider(() -> source.getAttribute(attribute)));
    }

    /**
     * Returns the name of the configuration the TypeScript sources of a source set are compiled against, for example
     * {@code typescriptCompileClasspath} for {@code main} and {@code testTypescriptCompileClasspath} for {@code test}.
     *
     * @param sourceSetName the source set name
     * @return the configuration name
     */
    public static String compileClasspathName(String sourceSetName) {
        return SourceSet.MAIN_SOURCE_SET_NAME.equals(sourceSetName)
            ? "typescriptCompileClasspath"
            : sourceSetName + "TypescriptCompileClasspath";
    }

    /**
     * Puts the npm packages of the tests on the class path of the tests, where the TypeScript run time finds them.
     */
    private static void configureNpmModules(Project project, MicronautTypeScriptExtension extension, Configuration compilerClasspath) {
        // the two alone, since the configuration cache keeps what the condition of a task refers to
        var nodeModules = extension.getNodeModules();
        var npmModules = extension.getNpmModules();
        var modules = project.getTasks().register(PACKAGE_NPM_MODULES_TASK_NAME, PackageNpmModules.class, task -> {
            task.setDescription("Writes the modules of the npm packages of the tests where the TypeScript run time finds them.");
            configureTool(project, extension, compilerClasspath, task);
            task.onlyIf("npm packages are named and installed (-P" + PROVISION_PROPERTY + ")",
                unused -> packagesAreNamed(nodeModules, npmModules));
            task.getPackages().convention(extension.getNpmModules());
            task.getDestinationDir().convention(project.getLayout().getBuildDirectory().dir("npm-modules"));
        });
        project.getDependencies().add(JavaPlugin.TEST_RUNTIME_ONLY_CONFIGURATION_NAME,
            outputWhere(project, modules, PackageNpmModules::getDestinationDir, () -> packagesAreNamed(nodeModules, npmModules)));
    }

    private static boolean packagesAreNamed(Provider<?> nodeModules, Provider<? extends Collection<?>> npmModules) {
        return nodeModules.isPresent() && !npmModules.get().isEmpty();
    }

    /**
     * Returns the output directory of a task that is skipped under some condition: nothing where it is, since the
     * directory then has what an earlier build wrote, or does not exist.
     */
    private static <T extends Task> ConfigurableFileCollection outputWhere(Project project,
                                                                           TaskProvider<T> task,
                                                                           Function<T, DirectoryProperty> output,
                                                                           BooleanSupplier runs) {
        return project.files(project.provider(() -> runs.getAsBoolean()
            ? List.of(output.apply(task.get()).getLocationOnly())
            : List.of())).builtBy(task);
    }

    private static void configureTool(Project project, MicronautTypeScriptExtension extension, Configuration compilerClasspath, AbstractTypeScriptTask task) {
        task.getCompilerClasspath().from(compilerClasspath);
        task.getNodeModules().convention(extension.getNodeModules());
        task.getJavaLauncher().convention(launcher(project));
    }

    private static Provider<JavaLauncher> launcher(Project project) {
        var toolchain = project.getExtensions().getByType(JavaPluginExtension.class).getToolchain();
        return project.getExtensions().getByType(JavaToolchainService.class).launcherFor(toolchain);
    }

    private static void configureTestTasks(Project project, MicronautTypeScriptExtension extension) {
        var tsc = extension.getTsc();
        project.getTasks().withType(Test.class).configureEach(test -> test.onlyIf(TOOLS_REASON, unused -> tsc.isPresent()));
        // GraalJS compiles JavaScript with the Graal compiler. The java-base plugin may be applied before or after
        // this one, so the arguments are removed once it has added them.
        project.getPlugins().withType(MicronautBuildJavaBasePlugin.class, unused ->
            project.getTasks().withType(Test.class).configureEach(test ->
                test.getJvmArgumentProviders().removeIf(C2TestJitArgumentProvider.class::isInstance)
            )
        );
    }

    /**
     * Hooks the {@code check} task of this project into the root {@code typescriptCheck} task, registering the latter
     * if the root project didn't. It fails where no TypeScript compiler is named or installed, rather than pass with
     * every test skipped.
     */
    private static void registerCheckTask(Project project, MicronautTypeScriptExtension extension) {
        var requireTools = project.getTasks().register(REQUIRE_TOOLS_TASK_NAME, task -> {
            task.setDescription("Fails unless a TypeScript compiler is named or installed.");
            var tsc = extension.getTsc();
            var path = project.getPath();
            task.doLast(new RequireTools(tsc, path));
        });
        var rootTasks = project.getRootProject().getTasks();
        TaskProvider<Task> typescriptCheck = rootTasks.getNames().contains(CHECK_TASK_NAME)
            ? rootTasks.named(CHECK_TASK_NAME)
            : rootTasks.register(CHECK_TASK_NAME, task -> {
                task.setGroup("verification");
                task.setDescription("Runs the checks of every project with TypeScript sources.");
            });
        var check = project.getTasks().named("check");
        typescriptCheck.configure(task -> task.dependsOn(requireTools, check));
    }

    private record RequireTools(Provider<String> tsc, String path) implements org.gradle.api.Action<Task> {
        @Override
        public void execute(Task task) {
            if (!tsc.isPresent()) {
                throw new GradleException("The TypeScript sources and tests of " + path + " are skipped, since no TypeScript compiler is named. "
                    + "-P" + PROVISION_PROPERTY + " has the build install one.");
            }
        }
    }
}
