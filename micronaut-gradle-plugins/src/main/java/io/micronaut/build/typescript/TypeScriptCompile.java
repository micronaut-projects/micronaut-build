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

import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.IgnoreEmptyDirectories;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Compiles TypeScript sources with the TypeScript compiler of Micronaut: the Java types that stand for the TypeScript
 * ones, their bean definitions, and the JavaScript the run time loads.
 * <p>
 * The compiler keeps its output, and compiles the sources that changed and those that depend on them. It takes whole
 * directories, so where include and exclude patterns leave out some of the sources of a directory, a copy of the
 * others under the temporary directory of the task is compiled.
 */
@DisableCachingByDefault(because = "The compiler keeps a record of what it wrote, which another checkout has no use for")
public abstract class TypeScriptCompile extends AbstractTypeScriptTask {

    private static final String MAIN_CLASS = "io.micronaut.typescript.tool.TypeScriptCompile";

    /**
     * @return The TypeScript sources, usually the {@code typescript} source directory set of a source set
     */
    @InputFiles
    @SkipWhenEmpty
    @IgnoreEmptyDirectories
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSource();

    /**
     * @return The directories of the {@link #getSource() sources}. The path of a source below its directory is its
     * Java package.
     */
    @Internal
    public abstract ConfigurableFileCollection getSourceRoots();

    /**
     * @return What the sources are compiled against
     */
    @Classpath
    public abstract ConfigurableFileCollection getClasspath();

    /**
     * @return The path of the native TypeScript compiler
     */
    @Input
    public abstract Property<String> getTsc();

    /**
     * @return The options of the processors, each of the form {@code -Akey=value}
     */
    @Input
    public abstract ListProperty<String> getCompilerArgs();

    /**
     * @return The directory the classes and the JavaScript are written to
     */
    @OutputDirectory
    public abstract DirectoryProperty getDestinationDir();

    /**
     * @return The directory the compiler keeps for its next run
     */
    @OutputDirectory
    public abstract DirectoryProperty getWorkDir();

    /**
     * @return The native compiler as a file: another one at the same path, as one installed again, is another input
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    protected FileCollection getTscFile() {
        return getTsc().isPresent() ? getObjects().fileCollection().from(getTsc().get()) : getObjects().fileCollection();
    }

    @TaskAction
    void compile() {
        FileCollection classpath = getClasspath();
        List<String> arguments = new ArrayList<>(List.of(
            "--incremental", "true",
            "--tsc", getTsc().get(),
            "--sources", getObjects().fileCollection().from(sourceDirectories()).getAsPath(),
            "--classpath", classpath.getAsPath(),
            "--output", getDestinationDir().get().getAsFile().getPath(),
            "--work", getWorkDir().get().getAsFile().getPath()
        ));
        if (getNodeModules().isPresent()) {
            arguments.addAll(List.of("--node-modules", getNodeModules().get()));
        }
        arguments.addAll(getCompilerArgs().get());
        runTool(MAIN_CLASS, classpath, arguments);
    }

    // The directories the compiler is given: a source directory whose sources are all included, and a copy of the
    // included ones otherwise
    private List<File> sourceDirectories() {
        Set<Path> included = paths(getSource().getAsFileTree());
        List<File> directories = new ArrayList<>();
        int index = 0;
        for (File root : getSourceRoots()) {
            Set<Path> all = paths(getObjects().fileTree().from(root));
            Set<Path> selected = new LinkedHashSet<>(all);
            selected.retainAll(included);
            if (selected.isEmpty()) {
                // nothing of it is compiled, as of a default directory that does not exist
                continue;
            }
            File copy = new File(getTemporaryDir(), "sources/" + index++);
            if (selected.equals(all)) {
                getFileSystemOperations().delete(spec -> spec.delete(copy));
                directories.add(root);
            } else {
                // a copy that is as it was keeps its times, and the compiler compiles what changed
                getFileSystemOperations().sync(spec -> {
                    spec.from(root, from -> from.include(element -> element.isDirectory() || selected.contains(element.getFile().toPath())));
                    spec.into(copy);
                    spec.setIncludeEmptyDirs(false);
                });
                directories.add(copy);
            }
        }
        return directories;
    }

    private static Set<Path> paths(FileCollection files) {
        Set<Path> paths = new LinkedHashSet<>();
        for (File file : files) {
            if (file.getName().endsWith(".ts")) {
                paths.add(file.toPath());
            }
        }
        return paths;
    }
}
