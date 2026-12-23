package io.micronaut.build.quality

import io.micronaut.build.AbstractFunctionalTest

class PomCheckerBuildRepositoryFunctionalTest extends AbstractFunctionalTest {

    void "#task of a subproject finds modules published to the build repository"() {
        given:
        withSample(sample)
        // The dependency is added to the POM only, so that Gradle itself doesn't try to resolve it
        file("$subproject/build.gradle") << """
            publishing.publications.withType(MavenPublication).configureEach {
                pom.withXml {
                    def root = asNode()
                    def dependencies = $managed
                        ? root.dependencyManagement[0].dependencies[0]
                        : (root.dependencies[0] ?: root.appendNode('dependencies'))
                    def dependency = dependencies.appendNode('dependency')
                    dependency.appendNode('groupId', 'com.example.local')
                    dependency.appendNode('artifactId', 'only-in-build-repo')
                    dependency.appendNode('version', '1.0.0')
                }
            }
            afterEvaluate {
                println "repositories=" + tasks.named('$task').get().repositories.get()
            }
        """
        file("build/repo/com/example/local/only-in-build-repo/1.0.0/only-in-build-repo-1.0.0.pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example.local</groupId>
  <artifactId>only-in-build-repo</artifactId>
  <version>1.0.0</version>
</project>
"""

        when:
        run ":$subproject:$task", *args

        then: "the task input doesn't depend on the location of the build"
        outputContains "repositories=[../build/repo, "
        tasks {
            succeeded ":$subproject:$task"
        }

        when: "the task runs again, from the configuration cache if it's enabled"
        // the first build creates buildSrc/gradle.properties, which invalidates its configuration cache entry
        run ":$subproject:$task", *args
        assert file("$subproject/build/reports/$task").deleteDir()
        assert file("$subproject/build/poms").deleteDir()
        run ":$subproject:$task", *args

        then:
        args.empty || result.output.contains("Reusing configuration cache")
        tasks {
            succeeded ":$subproject:$task"
        }

        where:
        // the generation of the POM of a BOM isn't compatible with the configuration cache
        sample                  | subproject    | task       | managed | args
        "test-micronaut-module" | "subproject1" | "checkPom" | false   | ["--configuration-cache"]
        "multi-project-bom"     | "freedom-bom" | "checkBom" | true    | []
    }
}
