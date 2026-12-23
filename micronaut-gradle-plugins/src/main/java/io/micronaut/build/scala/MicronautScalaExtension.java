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

import org.gradle.api.provider.Property;

/**
 * Configuration of the Scala compiler support, available under {@code micronautBuild.scala}.
 */
public abstract class MicronautScalaExtension {

    /**
     * The version of Scala. It is also part of the artifact name of the Micronaut compiler plugin, which is
     * published for exact compiler versions.
     * <p>
     * Defaults to the {@code scala} version of the version catalog (or the {@code scalaVersion} project property).
     *
     * @return the Scala version
     */
    public abstract Property<String> getScalaVersion();

    /**
     * The version of Micronaut Scala, which provides the compiler plugin
     * ({@code io.micronaut.scala:micronaut-inject-scala_<scalaVersion>}) and the runtime support
     * ({@code io.micronaut.scala:micronaut-runtime-scala}).
     * <p>
     * Defaults to the {@code micronaut-scala} version of the version catalog (or the {@code micronautScalaVersion}
     * project property). When it is empty, neither dependency is added, and the {@code scalaCompilerPlugins}
     * configuration must be populated explicitly.
     *
     * @return the Micronaut Scala version
     */
    public abstract Property<String> getMicronautScalaVersion();
}
