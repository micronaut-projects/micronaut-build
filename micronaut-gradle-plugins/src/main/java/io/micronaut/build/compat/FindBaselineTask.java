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

import io.micronaut.build.utils.ExternalURLService;
import io.micronaut.build.utils.ComparableVersion;
import io.micronaut.build.utils.VersionParser;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;

import javax.inject.Inject;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.List;

@CacheableTask
public abstract class FindBaselineTask extends DefaultTask {
    private static final byte[] EMPTY_BYTE_ARRAY = new byte[0];
    public static final int CACHE_IN_SECONDS = 3600;
    public static final int DEFAULT_MAX_ATTEMPTS = 4;
    public static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofSeconds(2);

    @Input
    public abstract Property<String> getBaseRepository();

    /**
     * The repository to look the Maven metadata up in when it does not exist
     * in the {@link #getBaseRepository() base repository}. It is not used when
     * the base repository fails for another reason.
     *
     * @return the URL of the fallback repository
     */
    @Input
    @Optional
    public abstract Property<String> getFallbackRepository();

    @Input
    public abstract Property<String> getGroupId();

    @Input
    public abstract Property<String> getArtifactId();

    @Input
    public abstract Property<String> getCurrentVersion();

    @Input
    protected Provider<Long> getTimestamp() {
        return getProviders().provider(() -> {
            long seconds = System.currentTimeMillis() / 1000;
            long base = seconds / CACHE_IN_SECONDS;
            return base * CACHE_IN_SECONDS;
        });
    }

    @Internal
    protected Provider<byte[]> getMavenMetadata() {
        Provider<String> artifactPath = getGroupId().zip(getArtifactId(), (groupId, artifactId) -> groupId.replace('.', '/') + "/" + artifactId + "/maven-metadata.xml");
        return getBaseRepository().zip(artifactPath, (baseUrl, path) ->
            fetch(baseUrl, path)
                .or(() -> java.util.Optional.ofNullable(getFallbackRepository().getOrNull()).flatMap(fallbackUrl -> fetch(fallbackUrl, path)))
                .orElse(EMPTY_BYTE_ARRAY)
        );
    }

    private java.util.Optional<byte[]> fetch(String repositoryUrl, String path) {
        // some repositories, like Google's Maven Central mirror, do not find paths with a double slash
        String url = repositoryUrl + (repositoryUrl.endsWith("/") ? "" : "/") + path;
        try {
            return getDownloader().get()
                .fetchFromURL(new URI(url), getMaxAttempts().getOrElse(DEFAULT_MAX_ATTEMPTS), getRetryBackoff().getOrElse(DEFAULT_RETRY_BACKOFF));
        } catch (URISyntaxException e) {
            throw new GradleException("Invalid URI: " + url, e);
        }
    }

    @Internal
    abstract Property<ExternalURLService> getDownloader();

    /**
     * The maximum number of attempts made to download the Maven metadata
     * when the download fails for another reason than the metadata not
     * existing (network errors, timeouts, server errors). Defaults to
     * {@value #DEFAULT_MAX_ATTEMPTS}, or the value of the
     * {@code micronaut.build.findBaseline.maxAttempts} Gradle property.
     *
     * @return the maximum number of attempts
     */
    @Internal
    public abstract Property<Integer> getMaxAttempts();

    /**
     * How long to wait before retrying a failed download. The wait doubles
     * after every further failure. Defaults to 2 seconds.
     *
     * @return the initial backoff
     */
    @Internal
    public abstract Property<Duration> getRetryBackoff();

    @Inject
    protected abstract ProviderFactory getProviders();

    @OutputFile
    public abstract RegularFileProperty getPreviousVersion();

    @TaskAction
    public void execute() throws IOException {
        byte[] metadata = getMavenMetadata().get();
        List<ComparableVersion> releases = MavenMetadataVersionHelper.findReleasesFrom(metadata);
        ComparableVersion current = VersionParser.parse(trimVersion());
        java.util.Optional<ComparableVersion> previous = MavenMetadataVersionHelper.findPreviousReleaseFor(current, releases);
        if (!previous.isPresent()) {
            throw new IllegalStateException("Could not find a previous version for " + current);
        }
        Files.write(getPreviousVersion().get().getAsFile().toPath(), previous.get().toString().getBytes("UTF-8"));
    }

    private String trimVersion() {
        String version = getCurrentVersion().get();
        int idx = version.indexOf('-');
        if (idx >= 0) {
            return version.substring(0, idx);
        }
        return version;
    }
}
