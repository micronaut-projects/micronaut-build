package io.micronaut.build.quality

import io.micronaut.build.AbstractFunctionalTest
import org.gradle.testkit.runner.TaskOutcome

class PomCheckerBuildRepositoryFunctionalTest extends AbstractFunctionalTest {

    void "#task of a subproject finds modules published to the build repository"() {
        given:
        withSample(sample)
        addDependencyToPom(subproject, managed)
        file("$subproject/build.gradle") << """
            afterEvaluate {
                println "repositories=" + tasks.named('$task').get().repositories.get()
            }
        """
        publishLocally()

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

    void "a result isn't reused after the build repository changes"() {
        given:
        withSample("test-micronaut-module")
        settingsFile << """
            buildCache {
                local { directory = new File(settingsDir, 'test-build-cache') }
            }
        """
        file("subproject1/test.pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <dependencies>
    <dependency>
      <groupId>com.example.local</groupId>
      <artifactId>only-in-build-repo</artifactId>
      <version>1.0.0</version>
    </dependency>
  </dependencies>
</project>
"""
        file("subproject1/build.gradle") << """
            afterEvaluate {
                tasks.named('checkPom') {
                    pomFile = file('test.pom')
                    // only search the build repository, so that no remote one is asked for a module it doesn't have
                    repositories = ['../build/repo']
                }
            }
        """
        publishLocally()

        when:
        run ':subproject1:checkPom', '--build-cache'

        then:
        tasks {
            succeeded ':subproject1:checkPom'
        }

        when: "nothing changed"
        assert file("subproject1/build/reports/checkPom").deleteDir()
        run ':subproject1:checkPom', '--build-cache'

        then:
        result.task(':subproject1:checkPom').outcome == TaskOutcome.FROM_CACHE

        when: "the module isn't in the build repository anymore"
        assert file("build/repo").deleteDir()
        fails ':subproject1:checkPom', '--build-cache'

        then:
        tasks {
            failed ':subproject1:checkPom'
        }
        outputContains "declares a non-resolvable dependency: com.example.local:only-in-build-repo:1.0.0"
    }

    /**
     * Adds the dependency to the POM only, so that Gradle itself doesn't try to resolve it.
     */
    private void addDependencyToPom(String subproject, boolean managed) {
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
        """
    }

    private void publishLocally() {
        file("build/repo/com/example/local/only-in-build-repo/1.0.0/only-in-build-repo-1.0.0.pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example.local</groupId>
  <artifactId>only-in-build-repo</artifactId>
  <version>1.0.0</version>
</project>
"""
    }
}
