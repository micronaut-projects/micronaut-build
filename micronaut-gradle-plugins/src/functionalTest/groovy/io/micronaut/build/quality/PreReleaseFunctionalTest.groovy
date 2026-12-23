package io.micronaut.build.quality

import io.micronaut.build.AbstractFunctionalTest

class PreReleaseFunctionalTest extends AbstractFunctionalTest {

    void "can run a pre-release check"() {
        given:
        withSample("test-micronaut-module")
        publishSnapshotLocally("io.micronaut.validation", "micronaut-validation", "666-SNAPSHOT")
        file("subproject1/build.gradle") << """
            dependencies {
                // We allows snapshot dependencies during development, but not for releasing
                implementation "io.micronaut.validation:micronaut-validation:666-SNAPSHOT"
            }
        """

        when:
        run 'checkPom'

        then: "snapshots are allowed during development"
        tasks {
            succeeded ':subproject1:checkPom'
            succeeded ':subproject2:checkPom'
        }

        when:
        fails 'preReleaseCheck', '--continue'

        then: "pre-release check captures snapshot dependencies"
        tasks {
            failed ':subproject1:checkPom'
            succeeded ':subproject2:checkPom'
        }
        outputContains "POM io.micronaut.project-template:micronaut-subproject1:1.0.0-SNAPSHOT (via io.micronaut.project-template:micronaut-subproject1:1.0.0-SNAPSHOT) declares a SNAPSHOT dependency on io.micronaut.validation:micronaut-validation:666-SNAPSHOT"
        errorOutputContains "POM verification failed"

        when:
        run 'preReleaseCheck', '-Dmicronaut.fail.on.snapshots=false', '--continue'

        then: "pre-release check can be configured to ignore snapshot dependencies"
        tasks {
            succeeded ':subproject1:checkPom'
            succeeded ':subproject2:checkPom'
        }
    }

    /**
     * Serves a module that no remote repository has from a local one searched first, so that remote ones are not asked for it.
     */
    private void publishSnapshotLocally(String group, String artifact, String version) {
        settingsFile << """
            // the shared repositories are only added if the build declares none, so add this one after them
            gradle.settingsEvaluated {
                def repositories = dependencyResolutionManagement.repositories
                def local = repositories.maven {
                    name = "LocalSnapshots"
                    url = new File(settingsDir, "snapshot-repo")
                    content { includeModule("${group}", "${artifact}") }
                }
                repositories.remove(local)
                repositories.addFirst(local)
            }
        """
        file("snapshot-repo/${group.replace('.', '/')}/${artifact}/${version}/${artifact}-${version}.pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>${group}</groupId>
  <artifactId>${artifact}</artifactId>
  <version>${version}</version>
</project>
"""
    }
}
