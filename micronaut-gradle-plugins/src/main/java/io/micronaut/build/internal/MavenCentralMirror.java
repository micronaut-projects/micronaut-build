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
package io.micronaut.build.internal;

import io.micronaut.build.utils.DefaultVersions;
import org.gradle.api.provider.ProviderFactory;

/**
 * Finds the Maven Central mirror that builds use. Not API.
 */
public final class MavenCentralMirror {
    private MavenCentralMirror() {
    }

    /**
     * Returns the {@code mavenCentralMirrorUrl} Gradle property, or the mirror published with the plugins
     * if the property is missing or blank.
     *
     * @param providers the provider factory
     * @return the mirror URL, blank if no mirror is configured
     */
    public static String url(ProviderFactory providers) {
        String configuredMirrorUrl = providers.gradleProperty("mavenCentralMirrorUrl").getOrNull();
        return configuredMirrorUrl == null || configuredMirrorUrl.isBlank()
            ? DefaultVersions.MAVEN_CENTRAL_MIRROR_URL
            : configuredMirrorUrl;
    }
}
