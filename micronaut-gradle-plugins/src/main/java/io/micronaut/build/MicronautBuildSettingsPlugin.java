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

import io.micronaut.build.internal.MavenCentralMirror;
import me.champeau.gradle.igp.IncludeGitPlugin;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.artifacts.repositories.ArtifactRepository;
import org.gradle.api.initialization.Settings;
import org.gradle.api.initialization.resolve.RepositoriesMode;
import org.gradle.api.logging.Logging;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Declares the Micronaut Build Settings extension.
 */
public class MicronautBuildSettingsPlugin implements Plugin<Settings> {

    @Override
    public void apply(Settings settings) {
        settings.getPluginManager().apply(IncludeGitPlugin.class);
        settings.getExtensions().create("micronautBuild", MicronautBuildSettingsExtension.class, settings);
    }

    static void configureDependencyRepositories(Settings settings, MicronautBuildSettingsExtension extension) {
        var management = settings.getDependencyResolutionManagement();
        settings.getGradle().settingsEvaluated(ignored -> {
            var repositories = management.getRepositories();
            if (repositories.stream().anyMatch(repository -> !extension.isSnapshotRepository(repository))) {
                return;
            }

            String mirrorUrl = MavenCentralMirror.url(settings.getProviders());
            if (mirrorUrl.isBlank()) {
                Logging.getLogger(MicronautBuildSettingsPlugin.class).warn(
                    "No Maven Central mirror is configured. "
                        + "Using Maven Central directly, which may cause rate limiting.");
            } else {
                repositories.maven(repository -> {
                    repository.setName("MavenCentralMirror");
                    repository.setUrl(mirrorUrl);
                });
            }
            repositories.gradlePluginPortal();
            repositories.mavenCentral();
        });
        settings.getGradle().beforeProject(project -> {
            var mode = management.getRepositoriesMode().get();
            project.getExtensions().add(
                "micronautDependencyRepositories",
                new SharedRepositories(mode, List.copyOf(management.getRepositories()))
            );
            var warned = new AtomicBoolean();
            project.getRepositories().configureEach(ignored -> {
                if (warned.compareAndSet(false, true)) {
                    project.getLogger().warn(
                        "Project '{}' declares dependency repositories. {} "
                            + "Move custom repositories to micronautBuild.additionalRepositories { ... } in settings.gradle(.kts).",
                        project.getPath(), mode == RepositoriesMode.PREFER_PROJECT
                            ? "These replace the settings repositories for this project."
                            : "The build uses settings repositories.");
                }
            });
        });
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

    private record SharedRepositories(RepositoriesMode mode, List<ArtifactRepository> repositories) {
    }

}
