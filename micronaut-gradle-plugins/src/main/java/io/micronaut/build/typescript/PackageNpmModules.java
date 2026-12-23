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

import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.util.ArrayList;
import java.util.List;

/**
 * Writes the modules of npm packages, and of the packages they need, where the TypeScript run time finds them on the
 * class path.
 */
@DisableCachingByDefault(because = "It copies files that are on this machine")
public abstract class PackageNpmModules extends AbstractTypeScriptTask {

    private static final String MAIN_CLASS = "io.micronaut.typescript.tool.NpmPackages";

    /**
     * @return The names of the packages
     */
    @Input
    public abstract ListProperty<String> getPackages();

    /**
     * @return The directory the modules are written to
     */
    @OutputDirectory
    public abstract DirectoryProperty getDestinationDir();

    @TaskAction
    void packageModules() {
        List<String> arguments = new ArrayList<>(List.of(getNodeModules().get(), getDestinationDir().get().getAsFile().getPath()));
        arguments.addAll(getPackages().get());
        runTool(MAIN_CLASS, getObjects().fileCollection(), arguments);
    }
}
