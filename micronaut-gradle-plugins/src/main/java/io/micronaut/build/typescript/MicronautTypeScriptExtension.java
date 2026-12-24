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

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/**
 * Configuration of the TypeScript support, available under {@code micronautBuild.typescript}.
 */
public abstract class MicronautTypeScriptExtension {

    /**
     * The version of Micronaut core whose TypeScript compiler, {@code io.micronaut:micronaut-inject-typescript},
     * compiles the sources.
     * <p>
     * Defaults to the {@code micronaut} version of the version catalog (or the {@code micronautVersion} project
     * property). When set to an empty string, no compiler is added to the {@code typescriptCompiler} configuration,
     * which a build that has the compiler among its own projects populates itself.
     *
     * @return the Micronaut core version providing the compiler
     */
    public abstract Property<String> getCompilerVersion();

    /**
     * The version of Micronaut Serialization, {@code io.micronaut.serde:micronaut-serde-jackson}, whose JSON mapper
     * the compiler reads and writes JSON with.
     * <p>
     * Defaults to the {@code micronaut-serde} version of the version catalog (or the {@code micronautSerdeVersion}
     * project property), and otherwise to a version this plugin knows. When set to an empty string none is added.
     *
     * @return the Micronaut Serialization version of the compiler
     */
    public abstract Property<String> getSerdeVersion();

    /**
     * The executable of the native TypeScript compiler. Defaults to the {@code micronaut.typescript.tsc} Gradle
     * property, then to the {@code MICRONAUT_TYPESCRIPT_TSC} environment variable, and with the
     * {@code micronaut.typescript.provision} Gradle property to the compiler the build installs.
     * <p>
     * Where it is absent the TypeScript sources are not compiled and the tests of the project are skipped, so that a
     * build that does not ask for TypeScript downloads nothing.
     *
     * @return the path of the compiler
     */
    public abstract Property<String> getTsc();

    /**
     * The {@code node_modules} directory with the npm packages of the tests, such as {@code vitest}. Defaults to the
     * {@code micronaut.typescript.node-modules} Gradle property, and with the {@code micronaut.typescript.provision}
     * Gradle property to the directory the build installs.
     *
     * @return the path of the directory
     */
    public abstract Property<String> getNodeModules();

    /**
     * The {@code package-lock.json} that pins what the build installs. Without one it is the lock the TypeScript
     * compiler of Micronaut core carries, which pins the native compiler that release is written for and Vitest. A
     * project whose tests need other npm packages names a lock of its own, which must pin the same native compiler.
     *
     * @return the lock
     */
    public abstract RegularFileProperty getLockFile();

    /**
     * The npm packages whose modules are put on the class path of the tests, with the packages they need, where the
     * TypeScript run time finds them. Defaults to {@code vitest}, which the test files written against Vitest import.
     *
     * @return the names of the packages
     */
    public abstract ListProperty<String> getNpmModules();

    /**
     * The options of the processors for every {@link TypeScriptCompile} task of the project, each of the form
     * {@code -Akey=value}.
     *
     * @return the options
     */
    public abstract ListProperty<String> getCompilerArgs();
}
