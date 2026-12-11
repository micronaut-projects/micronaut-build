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
package io.micronaut.build;

import io.micronaut.build.utils.DefaultVersions;
import me.champeau.gradle.igp.IncludeGitPlugin;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.repositories.ArtifactRepository;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.artifacts.dsl.RepositoryHandler;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.resolve.RepositoriesMode;
import org.gradle.api.logging.Logging;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Configures the shared dependency repositories and declares the Micronaut Build Settings extension.
 */
public class MicronautBuildSettingsPlugin implements Plugin<Settings> {

    @Override
    public void apply(Settings settings) {
        configureDependencyRepositories(settings);
        settings.getPluginManager().apply(IncludeGitPlugin.class);
        settings.getExtensions().create("micronautBuild", MicronautBuildSettingsExtension.class, settings);
    }

    private static void configureDependencyRepositories(Settings settings) {
        var management = settings.getDependencyResolutionManagement();
        String configuredMirrorUrl = settings.getProviders().gradleProperty("mavenCentralMirrorUrl").getOrNull();
        String mirrorUrl = configuredMirrorUrl == null || configuredMirrorUrl.isBlank()
            ? DefaultVersions.MAVEN_CENTRAL_MIRROR_URL
            : configuredMirrorUrl;
        var repositories = management.getRepositories();
        URI resolvedMirrorUrl = mirrorUrl.isBlank() ? null : repositories.maven(repository -> configureMirror(repository, mirrorUrl)).getUrl();
        if (resolvedMirrorUrl == null) {
            Logging.getLogger(MicronautBuildSettingsPlugin.class).warn(
                "No Maven Central mirror is configured. "
                    + "Using Maven Central directly, which may cause rate limiting.");
        }
        repositories.mavenCentral();
        settings.getGradle().beforeProject(project -> project.getExtensions().add(
            "micronautDependencyRepositories",
            new SharedRepositories(management.getRepositoriesMode().get(), List.copyOf(repositories), resolvedMirrorUrl)
        ));
    }

    static void preserveProjectRepositoryFallback(Project project) {
        var shared = project.getExtensions().findByType(SharedRepositories.class);
        if (shared == null || shared.mode != RepositoriesMode.PREFER_PROJECT) {
            return;
        }
        var repositories = project.getRepositories();
        var fallbacks = new ArrayList<MavenArtifactRepository>(2);
        if (!repositories.isEmpty()) {
            addProjectFallbacks(repositories, shared.mirrorUrl, fallbacks);
        }
        repositories.whenObjectAdded(repository -> {
            if (fallbacks.contains(repository)) {
                return;
            }
            if (repositories.size() == 1) {
                // The first project repository replaces the settings repository list.
                fallbacks.clear();
                addProjectFallbacks(repositories, shared.mirrorUrl, fallbacks);
                return;
            }
            // Move only the repositories this plugin added.
            for (var fallback : List.copyOf(fallbacks)) {
                if (repositories.remove(fallback) && !hasMavenRepository(repositories, fallback.getUrl())) {
                    repositories.addLast(fallback);
                } else {
                    fallbacks.remove(fallback);
                }
            }
        });
    }

    private static void addProjectFallbacks(RepositoryHandler repositories, URI mirrorUrl,
                                            List<MavenArtifactRepository> fallbacks) {
        if (mirrorUrl != null && !hasMavenRepository(repositories, mirrorUrl)) {
            repositories.maven(repository -> {
                configureMirror(repository, mirrorUrl);
                fallbacks.add(repository);
            });
        }
        if (!hasMavenRepository(repositories, URI.create(RepositoryHandler.MAVEN_CENTRAL_URL))) {
            repositories.mavenCentral(fallbacks::add);
        }
    }

    private static void configureMirror(MavenArtifactRepository repository, Object mirrorUrl) {
        repository.setName("MavenCentralMirror");
        repository.setUrl(mirrorUrl);
    }

    private static boolean hasMavenRepository(RepositoryHandler repositories, URI url) {
        return repositories.withType(MavenArtifactRepository.class).stream()
            .anyMatch(repository -> url.equals(repository.getUrl()));
    }

    /**
     * Returns the repositories for tools that resolve outside Gradle's regular project configurations.
     */
    public static Collection<ArtifactRepository> effectiveRepositories(Project project) {
        var shared = project.getExtensions().findByType(SharedRepositories.class);
        var projectRepositories = project.getRepositories();
        if (shared == null || (shared.mode == RepositoriesMode.PREFER_PROJECT && !projectRepositories.isEmpty())) {
            return projectRepositories;
        }
        return shared.repositories;
    }

    private record SharedRepositories(RepositoriesMode mode, List<ArtifactRepository> repositories, URI mirrorUrl) {
    }

}
