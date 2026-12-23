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

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileSystemOperations;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

import javax.inject.Inject;
import java.util.List;

/**
 * A task that runs one of the tools of Micronaut's TypeScript compiler in a JVM of its own.
 */
@DisableCachingByDefault(because = "A task that extends it says whether its output is worth caching")
public abstract class AbstractTypeScriptTask extends DefaultTask {

    /**
     * @return The class path of the TypeScript compiler of Micronaut
     */
    @Classpath
    public abstract ConfigurableFileCollection getCompilerClasspath();

    /**
     * @return The path of the {@code node_modules} directory of the npm packages
     */
    @Input
    @Optional
    public abstract Property<String> getNodeModules();

    /**
     * @return The Java launcher that runs the tool
     */
    @Nested
    public abstract Property<JavaLauncher> getJavaLauncher();

    /**
     * What tells one installation of npm packages from another where the directory is the same: the file a package
     * manager keeps in the directory, which pins every package however deep it is, and the description of each
     * package at the top.
     *
     * @return The files that say what is installed
     */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    protected FileCollection getInstalledPackages() {
        if (!getNodeModules().isPresent()) {
            return getObjects().fileCollection();
        }
        return getObjects().fileTree().from(getNodeModules().get()).matching(pattern ->
            pattern.include("*/package.json", "@*/*/package.json", ".package-lock.json", ".modules.yaml", ".yarn-state.yml", ".yarn-integrity"));
    }

    @Inject
    protected abstract ExecOperations getExecOperations();

    @Inject
    protected abstract FileSystemOperations getFileSystemOperations();

    @Inject
    protected abstract ObjectFactory getObjects();

    /**
     * Runs a tool.
     *
     * @param mainClass The class of the tool
     * @param classpath What the tool finds beside its own classes
     * @param arguments The arguments of the tool
     */
    void runTool(String mainClass, FileCollection classpath, List<String> arguments) {
        getExecOperations().javaexec(spec -> {
            spec.setExecutable(getJavaLauncher().get().getExecutablePath().getAsFile().getPath());
            spec.classpath(getCompilerClasspath(), classpath);
            spec.getMainClass().set(mainClass);
            spec.args(arguments);
        });
    }
}
