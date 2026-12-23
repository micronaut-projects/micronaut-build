package io.micronaut.build.compat

import io.micronaut.build.AbstractFunctionalTest

class BinaryCompatibilityBaselineFunctionalTest extends AbstractFunctionalTest {

    def "findBaseline uses the mirror of the shared settings (mavenCentralMirrorUrl: #mirrorUrl)"() {
        given:
        withSample("test-micronaut-module")
        if (mirrorUrl != null) {
            gradlePropertiesFile << "\nmavenCentralMirrorUrl=${mirrorUrl}\n"
        }
        def rootProperties = new Properties()
        new File('../gradle.properties').withReader('UTF-8') { rootProperties.load(it) }
        String expectedMirror = mirrorUrl ?: rootProperties.getProperty('mavenCentralMirrorUrl', '')
        String central = 'https://repo1.maven.org/maven2'
        file("subproject1/build.gradle") << """
            tasks.named("findBaseline").get().with {
                assert baseRepository.get() == ${expectedMirror.isBlank() ? "'$central'" : "rootProject.uri('$expectedMirror').toString()"}
                assert fallbackRepository.getOrNull() == ${expectedMirror.isBlank() ? 'null' : "'$central'"}
            }
        """

        expect:
        run ':subproject1:help'

        where:
        mirrorUrl << [null, '', 'https://consumer.example.com/maven2/', 'mirror-repo']
    }

    def "findBaseline reads the metadata from the configured mirror"() {
        given:
        withSample("test-micronaut-module")
        gradlePropertiesFile << "\nmavenCentralMirrorUrl=mirror-repo/\n"
        file("mirror-repo/io/micronaut/project-template/micronaut-subproject1/maven-metadata.xml").text = """
            <metadata>
              <groupId>io.micronaut.project-template</groupId>
              <artifactId>micronaut-subproject1</artifactId>
              <versioning><versions><version>0.9.0</version></versions></versioning>
            </metadata>
        """.trim()

        when:
        run ':subproject1:findBaseline', '--configuration-cache'

        then:
        file("subproject1/build/baseline.txt").text == "0.9.0"
    }

    def "japiCmp compares against the baseline found by findBaseline on the first run"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved()

        expect:
        !file("subproject1/build/baseline.txt").exists()

        when:
        fails ':subproject1:japiCmp'

        then:
        tasks {
            succeeded ':subproject1:findBaseline'
            failed ':subproject1:japiCmp'
        }
        file("subproject1/build/baseline.txt").text == "0.9.0"
        errorOutputContains 'Detected binary changes'
        file("subproject1/build/reports/binary-compatibility-subproject1.html").text.contains("against 0.9.0")
    }

    def "japiCmp resolves the baseline from a repository the build declares after applying the plugin"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved(false)
        // like a build whose repositories block follows its plugins block
        file("subproject1/build.gradle") << """
            repositories {
                maven { url = rootProject.layout.buildDirectory.dir("repo").get().asFile }
            }
        """

        when:
        fails ':subproject1:japiCmp'

        then:
        tasks {
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        file("subproject1/build/reports/binary-compatibility-subproject1.html").text.contains("against 0.9.0")
    }

    def "japiCmp does not resolve the baseline from a repository the build removed after applying the plugin"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved(false)
        // a repository that cannot be reached, removed again and replaced by the one holding the baseline
        file("subproject1/build.gradle") << """
            def unreachable = repositories.maven {
                name = "removedLater"
                url = "http://127.0.0.1:1/unreachable"
            }
            repositories.remove(unreachable)
            repositories {
                maven { url = rootProject.layout.buildDirectory.dir("repo").get().asFile }
            }
        """

        when:
        fails ':subproject1:japiCmp'

        then:
        tasks {
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        !result.output.contains('127.0.0.1:1')
    }

    def "japiCmp does not resolve the baseline from a repository the build replaces in a later afterEvaluate callback"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved(false)
        // the replacement happens in a callback registered after the plugin's own
        file("subproject1/build.gradle") << """
            def unreachable = repositories.maven {
                name = "replacedLater"
                url = "http://127.0.0.1:1/unreachable"
            }
            afterEvaluate {
                repositories.remove(unreachable)
                repositories.maven { url = rootProject.layout.buildDirectory.dir("repo").get().asFile }
            }
        """

        when:
        fails ':subproject1:japiCmp'

        then:
        tasks {
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        !result.output.contains('127.0.0.1:1')
    }

    def "japiCmp resolves a baseline that depends on a library published only as #description"() {
        given:
        withSample("test-micronaut-module")
        // like the Gradle Tooling API, whose Gradle metadata only has a variant with shadowed bundling
        publishBundledOnlyLibrary(bundlings)
        settingsFile << """
            gradle.settingsEvaluated {
                def repositories = dependencyResolutionManagement.repositories
                def shaded = repositories.maven { url = new File(settingsDir, "shaded-repo") }
                repositories.exclusiveContent {
                    forRepositories(shaded)
                    filter { includeModule("com.example", "shaded-only") }
                }
            }
        """
        file("subproject1/build.gradle") << """
            dependencies {
                implementation "com.example:shaded-only:1.0"
            }
        """
        publishBaselineWithConstructorLaterRemoved()

        when:
        fails ':subproject1:japiCmp'

        then:
        tasks {
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        file("subproject1/build/reports/binary-compatibility-subproject1.html").text.contains("against 0.9.0")

        where:
        description                       | bundlings
        'a shaded runtime'                | ['shadowed']
        'an embedded and a shaded runtime' | ['embedded', 'shadowed']
    }

    def "japiCmp fails instead of comparing against nothing when the configuration cache resolves the baseline before findBaseline"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved()

        when:
        fails ':subproject1:japiCmp', '--configuration-cache'

        then:
        tasks {
            succeeded ':subproject1:findBaseline'
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'No baseline was resolved for io.micronaut.project-template:micronaut-subproject1'

        when:
        fails ':subproject1:japiCmp', '--configuration-cache'

        then:
        tasks {
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        file("subproject1/build/reports/binary-compatibility-subproject1.html").text.contains("against 0.9.0")
    }

    def "japiCmp is skipped when the build turns findBaseline off without a baseline version"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved()
        file("subproject1/build.gradle") << """
            tasks.named("findBaseline") {
                enabled = false
            }
        """

        when:
        run ':subproject1:japiCmp', '--configuration-cache'

        then:
        tasks {
            skipped ':subproject1:findBaseline'
            skipped ':subproject1:japiCmp'
        }

        when:
        run ':subproject1:japiCmp', '--configuration-cache'

        then:
        outputContains 'Reusing configuration cache.'
        tasks {
            skipped ':subproject1:findBaseline'
            skipped ':subproject1:japiCmp'
        }
    }

    def "japiCmp uses a baseline set after task realization with configuration cache #configurationCache"() {
        given:
        withSample("test-micronaut-module")
        publishBaselineWithConstructorLaterRemoved()
        file("subproject1/build.gradle") << """
            tasks.named("findBaseline") {
                enabled = false
            }
            afterEvaluate {
                tasks.named("japiCmp").get()
                assert !micronautBuild.binaryCompatibility.baselineVersion.isPresent()
            }
            afterEvaluate {
                micronautBuild.binaryCompatibility.baselineVersion = "0.9.0"
            }
        """

        when:
        fails ':subproject1:japiCmp', configurationCache ? '--configuration-cache' : '--no-configuration-cache'

        then:
        tasks {
            skipped ':subproject1:findBaseline'
            failed ':subproject1:japiCmp'
        }
        errorOutputContains 'Detected binary changes'
        file("subproject1/build/reports/binary-compatibility-subproject1.html").text.contains("against 0.9.0")

        where:
        configurationCache << [false, true]
    }

    private void publishBundledOnlyLibrary(List<String> bundlings) {
        def dir = file("shaded-repo/com/example/shaded-only/1.0")
        dir.mkdirs()
        def jar = new File(dir, "shaded-only-1.0.jar")
        new java.util.jar.JarOutputStream(new FileOutputStream(jar)).close()
        new File(dir, "shaded-only-1.0.pom").text = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <!-- do_not_remove: published-with-gradle-metadata -->
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example</groupId>
  <artifactId>shaded-only</artifactId>
  <version>1.0</version>
</project>
"""
        def bytes = jar.bytes
        def hash = { String algorithm -> java.security.MessageDigest.getInstance(algorithm).digest(bytes).encodeHex().toString() }
        def variants = bundlings.collect { bundling -> """
    {
      "name": "${bundling}RuntimeElements",
      "attributes": {
        "org.gradle.category": "library",
        "org.gradle.dependency.bundling": "${bundling}",
        "org.gradle.libraryelements": "jar",
        "org.gradle.usage": "java-runtime"
      },
      "files": [
        {
          "name": "shaded-only-1.0.jar",
          "url": "shaded-only-1.0.jar",
          "size": ${bytes.length},
          "sha512": "${hash('SHA-512')}",
          "sha256": "${hash('SHA-256')}",
          "sha1": "${hash('SHA-1')}",
          "md5": "${hash('MD5')}"
        }
      ]
    }""" }.join(",")
        new File(dir, "shaded-only-1.0.module").text = """{
  "formatVersion": "1.1",
  "component": { "group": "com.example", "module": "shaded-only", "version": "1.0" },
  "variants": [${variants}
  ]
}
"""
    }

    private void publishBaselineWithConstructorLaterRemoved(boolean repositoryInSettings = true) {
        def dummy = file("subproject1/src/main/java/io/micronaut/subproject1/Dummy1.java")
        def original = dummy.text
        dummy.text = original.replace("public boolean itWorks()", "public Dummy1() {\n  }\n\n  public Dummy1(String removedLater) {\n  }\n\n  public boolean itWorks()")
        gradlePropertiesFile.text = gradlePropertiesFile.text.replace("projectVersion=1.0.0-SNAPSHOT", "projectVersion=0.9.0")
        run ':subproject1:publishAllPublicationsToBuildRepository'

        dummy.text = original
        gradlePropertiesFile.text = gradlePropertiesFile.text.replace("projectVersion=0.9.0", "projectVersion=0.9.1-SNAPSHOT")
        if (repositoryInSettings) {
            settingsFile << """
                addLocalBaselineRepository()
            """
        } else {
            settingsFile << """
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.PREFER_PROJECT
                    // The baseline only exists in the repository the test declares: do not ask remote ones for it.
                    repositories.configureEach {
                        content { excludeGroup("io.micronaut.project-template") }
                    }
                }
                // These tests exercise projects that explicitly manage their own repositories.
                gradle.beforeProject { p ->
                    if (p.path == ':subproject1') {
                        p.repositories.addAll(dependencyResolutionManagement.repositories.toList())
                    }
                }
            """
        }
        // findBaseline looks the previous release up in the published maven-metadata.xml
        file("subproject1/build.gradle") << """
            tasks.named("findBaseline") {
                baseRepository = rootProject.layout.buildDirectory.dir("repo").get().asFile.toURI().toString()
            }
        """
        // a fresh checkout: nothing left behind by the publishing build
        assert file("subproject1/build").deleteDir()
    }
}
