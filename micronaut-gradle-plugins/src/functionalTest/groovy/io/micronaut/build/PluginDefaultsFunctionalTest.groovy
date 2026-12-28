package io.micronaut.build

import groovy.json.JsonOutput

import java.nio.file.Files
import java.nio.file.Path
import java.util.jar.JarOutputStream

class PluginDefaultsFunctionalTest extends AbstractFunctionalTest {

    void "defaults to Java 25"() {
        given:
        withSample("test-micronaut-module")

        file("subproject1/build.gradle") << """
            tasks.register("printJavaVersion") {
                doLast {
                    println "Java version: \${micronautBuild.javaVersion.get()}"
                }
            }
        """

        when:
        debug = true
        run 'printJavaVersion'

        then:
        outputContains "Java version: 25"
    }

    void "test java defaults to current JDK"() {
        given:
        withSample("test-micronaut-module")

        file("subproject1/build.gradle") << """
            tasks.register("printJavaVersion") {
                doLast {
                    println "Java version: \${micronautBuild.testJavaVersion.get()}"
                }
            }
        """

        when:
        debug = true
        run 'printJavaVersion'

        then:
        outputContains "Java version: ${System.getProperty('CURRENT_JDK')}"
    }

    void "writes micronaut build version for build logic included builds"() {
        given:
        settingsFile << """
            pluginManagement {
                repositories {
                    gradlePluginPortal()
                    mavenCentral()
                }
            }

            plugins {
                id 'io.micronaut.build.shared.settings'
            }

            rootProject.name = 'test-build-logic'
            includeBuild 'build-logic'
        """
        buildFile << ""
        writeIncludedBuild("build-logic")

        when:
        run 'help'

        then:
        file("build-logic/gradle.properties").text.contains("micronaut-build-version=")
    }

    void "writes micronaut build version for configured included build directory"() {
        given:
        settingsFile << """
            pluginManagement {
                repositories {
                    gradlePluginPortal()
                    mavenCentral()
                }
            }

            plugins {
                id 'io.micronaut.build.shared.settings'
            }

            micronautBuild {
                micronautBuildVersionDirectories.add('custom-build-logic')
            }

            rootProject.name = 'test-custom-build-logic'
            includeBuild 'custom-build-logic'
        """
        buildFile << ""
        writeIncludedBuild("custom-build-logic")
        file("other-build-logic/settings.gradle") << "rootProject.name = 'other-build-logic'"

        when:
        run 'help'

        then:
        file("custom-build-logic/gradle.properties").text.contains("micronaut-build-version=")
        !file("other-build-logic/gradle.properties").exists()
    }

    void "rejects unsafe micronaut build version directory"() {
        given:
        settingsFile << """
            plugins {
                id 'io.micronaut.build.shared.settings'
            }

            micronautBuild {
                micronautBuildVersionDirectories.add('../outside')
            }
        """
        buildFile << ""

        when:
        fails 'help'

        then:
        errorOutputContains "Micronaut build version directory must stay under the settings root: ../outside"
    }

    void "rejects configured micronaut build version directory symlink outside settings root"() {
        given:
        settingsFile << """
            plugins {
                id 'io.micronaut.build.shared.settings'
            }

            micronautBuild {
                micronautBuildVersionDirectories.add('custom-build-logic')
            }
        """
        buildFile << ""
        Path outsideDirectory = Files.createTempDirectory(testDirectory.parent, "outside-build-logic")
        Files.createSymbolicLink(testDirectory.resolve("custom-build-logic"), outsideDirectory)

        when:
        fails 'help'

        then:
        errorOutputContains "Micronaut build version directory must stay under the settings root: custom-build-logic"
        !outsideDirectory.resolve("gradle.properties").toFile().exists()
    }

    void "rejects default micronaut build version directory symlink outside settings root"() {
        given:
        settingsFile << """
            plugins {
                id 'io.micronaut.build.shared.settings'
            }
        """
        buildFile << ""
        Path outsideDirectory = Files.createTempDirectory(testDirectory.parent, "outside-build-logic")
        Files.createSymbolicLink(testDirectory.resolve("build-logic"), outsideDirectory)

        when:
        fails 'help'

        then:
        errorOutputContains "Micronaut build version directory must stay under the settings root: build-logic"
        !outsideDirectory.resolve("gradle.properties").toFile().exists()
    }

    void "can detect accidental upgrade of Micronaut"() {
        given:
        withSample("test-micronaut-module")

        file("subproject1/build.gradle") << """
            dependencies {
                implementation("io.micronaut:micronaut-core:4.8.4")
            }
        """

        when:
        fails 'compileJava'

        then:
        errorOutputContains "Micronaut version mismatch: project declares 4.6.3 but resolved version is 4.8.4. You probably have a dependency which triggered an upgrade of micronaut-core. In order to determine where it comes from, you can run ./gradlew --dependencyInsight --configuration compileClasspath --dependency io.micronaut:micronaut-core"
    }

    void "can use JUnit5 instead of Spock"() {
        given:
        withSample("test-micronaut-module")

        when:
        run 'testClasses'

        then:
        tasks {
            succeeded ':subproject1:compileTestGroovy' // uses Spock by default
            succeeded ':subproject2:compileTestJava' // overrides to JUnit5
        }
    }

    void "nullaway is opt-in for module projects"() {
        given:
        withSample("test-micronaut-module")

        file("subproject1/build.gradle") << """
            tasks.register("verifyNullAwayIsOptIn") {
                doLast {
                    assert project.extensions.findByName("micronautNullAway") == null
                    assert project.configurations.findByName("errorprone") == null
                    assert !project.pluginManager.hasPlugin("net.ltgt.errorprone")
                }
            }
        """

        when:
        run ':subproject1:verifyNullAwayIsOptIn'

        then:
        noExceptionThrown()
    }

    void "shared settings supply default dependency repositories (#mode, #consumerMirrorUrl, custom: #customSettingsRepository)"() {
        given:
        if (consumerMirrorUrl != null) {
            gradlePropertiesFile << "mavenCentralMirrorUrl=${consumerMirrorUrl}\n"
        }
        def rootProperties = new Properties()
        new File('../gradle.properties').withReader('UTF-8') { rootProperties.load(it) }
        String mirrorUrl = consumerMirrorUrl ?: rootProperties.getProperty('mavenCentralMirrorUrl', '')
        boolean hasMirror = !mirrorUrl.isBlank()
        String expectedRepositories = customSettingsRepository
            ? "uri('custom-repo')"
            : (hasMirror ? "uri('${mirrorUrl}'), " : '') + "uri('https://repo.maven.apache.org/maven2/')"
        settingsFile << """
            plugins {
                id 'io.micronaut.build.shared.settings'
            }
            rootProject.name = 'shared-repositories'

            dependencyResolutionManagement {
                ${mode == 'PREFER_PROJECT' ? '' : "repositoriesMode.set(RepositoriesMode.${mode})"}
                ${customSettingsRepository ? "repositories { maven { url = uri('custom-repo') } }" : ''}
            }
            assert dependencyResolutionManagement.repositoriesMode.get() == RepositoriesMode.${mode}
        """
        buildFile << """
            plugins {
                id 'io.micronaut.build.internal.version-catalog-updates'
                id 'io.micronaut.build.internal.base'
            }

            ${mode == 'PREFER_SETTINGS' ? "repositories { maven { name = 'Private'; url = uri('private-repo') } }" : ''}
            assert repositories*.name == ${mode == 'PREFER_SETTINGS' ? "['Private']" : '[]'}
            assert tasks.named('updateVersionCatalogs').get().repositoryBaseUris.get() == [${expectedRepositories}]
        """

        when:
        run 'help'

        then:
        result.output.contains('Using Maven Central directly, which may cause rate limiting.') ==
            (!hasMirror && !customSettingsRepository)

        where:
        mode                    | consumerMirrorUrl                       | customSettingsRepository
        'PREFER_PROJECT'        | null                                    | false
        'PREFER_SETTINGS'       | null                                    | false
        'FAIL_ON_PROJECT_REPOS' | null                                    | false
        'PREFER_PROJECT'        | ''                                      | false
        'PREFER_PROJECT'        | 'https://consumer.example.com/maven2/'  | false
        'PREFER_PROJECT'        | 'https://consumer.example.com/maven2/'  | true
    }

    void "catalog imports resolve with #pluginId (snapshots: #withSnapshots, custom: #customRepository)"() {
        given:
        gradlePropertiesFile << 'mavenCentralMirrorUrl=mirror-repo\ndevelocity.enabled=false\n'
        String expectedRepositories = customRepository
            ? "uri('mirror-repo')"
            : "uri('mirror-repo'), uri('https://repo.maven.apache.org/maven2/')"
        if (withSnapshots) {
            expectedRepositories = "uri('https://central.sonatype.com/repository/maven-snapshots/'), ${expectedRepositories}"
        }
        def catalog = 'mirror-repo/io/micronaut/micronaut-example-bom/1.0/micronaut-example-bom-1.0'
        file("${catalog}.pom").text = '''
            <project>
                <!-- do_not_remove: published-with-gradle-metadata -->
                <modelVersion>4.0.0</modelVersion>
                <groupId>io.micronaut</groupId>
                <artifactId>micronaut-example-bom</artifactId>
                <version>1.0</version>
            </project>
        '''
        file("${catalog}.module").text = JsonOutput.toJson([
            formatVersion: '1.1',
            component: [group: 'io.micronaut', module: 'micronaut-example-bom', version: '1.0'],
            variants: [[
                name: 'versionCatalogElements',
                attributes: ['org.gradle.category': 'platform', 'org.gradle.usage': 'version-catalog'],
                files: [[name: 'micronaut-example-bom-1.0.toml', url: 'micronaut-example-bom-1.0.toml']]
            ]]
        ])
        file("${catalog}.toml").text = '[versions]\nexample = "1.2.3"\n'

        settingsFile << """
            plugins {
                id '${pluginId}'
            }
            rootProject.name = 'catalog-repositories'

            ${withSnapshots ? 'micronautBuild.addSnapshotRepository()' : ''}
            micronautBuild.importMicronautCatalogFromGAV('io.micronaut:micronaut-example-bom:1.0')
            ${customRepository ? "dependencyResolutionManagement.repositories.maven { url = uri('mirror-repo') }" : ''}

            gradle.settingsEvaluated {
                def repositories = dependencyResolutionManagement.repositories
                assert repositories*.url == [${expectedRepositories}]
                ${withSnapshots ? "repositories.first().url = uri('snapshot-repo')" : ''}
            }
        """
        buildFile << '''
            assert mnExample.versions.example.get() == '1.2.3'
        '''

        expect:
        run 'help'

        where:
        pluginId                                 | withSnapshots | customRepository
        'io.micronaut.build.shared.settings'      | true          | false
        'io.micronaut.build.internal.develocity'  | false         | false
        'io.micronaut.build.internal.develocity'  | false         | true
    }

    void "standalone Develocity preserves settings repositories without a catalog import (custom: #customRepository)"() {
        given:
        gradlePropertiesFile << 'develocity.enabled=false\n'
        String repositories = customRepository ? """
            dependencyResolutionManagement.repositories.maven {
                name = 'Private'
                url = uri('private-repo')
            }
        """ : ''
        settingsFile << """
            plugins {
                id 'io.micronaut.build.internal.develocity'
            }
            rootProject.name = 'standalone-develocity'
            ${repositories}
            gradle.settingsEvaluated {
                assert dependencyResolutionManagement.repositories*.name == ${customRepository ? "['Private']" : '[]'}
            }
        """
        buildFile << ''

        expect:
        run 'help'

        where:
        customRepository << [false, true]
    }

    void "standalone Develocity resolves a release dependency when snapshots are enabled"() {
        given:
        gradlePropertiesFile << 'mavenCentralMirrorUrl=mirror-repo\ndevelocity.enabled=false\n'
        writeMavenLibrary('mirror-repo', 'release-library')
        settingsFile << '''
            plugins {
                id 'io.micronaut.build.internal.develocity'
            }
            rootProject.name = 'standalone-develocity-snapshots'
            micronautBuild.addSnapshotRepository()
            gradle.settingsEvaluated {
                def repositories = dependencyResolutionManagement.repositories
                assert repositories*.url == [
                    uri('https://central.sonatype.com/repository/maven-snapshots/'),
                    uri('mirror-repo'),
                    uri('https://repo.maven.apache.org/maven2/')
                ]
                repositories.first().url = uri('snapshot-repo')
            }
        '''
        buildFile << '''
            plugins {
                id 'java'
            }
            dependencies {
                implementation 'com.example:release-library:1.0'
            }
            tasks.register('resolveDependencies') {
                doLast {
                    assert configurations.runtimeClasspath.singleFile.name == 'release-library-1.0.jar'
                }
            }
        '''

        expect:
        run 'resolveDependencies'
    }

    void "additional repositories extend the shared defaults for all projects and retain content filters"() {
        given:
        gradlePropertiesFile << 'mavenCentralMirrorUrl=mirror-repo\n'
        writeMavenLibrary('mirror-repo', 'shared-library')
        writeMavenLibrary('private-repo', 'private-library')
        writeMavenLibrary('private-repo', 'excluded-library')
        settingsFile << '''
            plugins {
                id 'io.micronaut.build.shared.settings'
            }
            rootProject.name = 'additional-repositories'
            include 'one', 'two'
            dependencyResolutionManagement.repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
            micronautBuild {
                additionalRepositories {
                    maven {
                        url = uri('private-repo')
                        content { includeModule('com.example', 'private-library') }
                    }
                }
            }
            gradle.settingsEvaluated {
                def repositories = dependencyResolutionManagement.repositories
                assert repositories*.url == [
                    uri('mirror-repo'), uri('https://repo.maven.apache.org/maven2/'), uri('private-repo')
                ]
                repositories[1].url = uri('empty-central')
            }
        '''
        ['one', 'two'].each { name ->
            file("${name}/build.gradle") << '''
                plugins { id 'java' }
                assert repositories.empty
                dependencies {
                    implementation 'com.example:shared-library:1.0'
                    implementation 'com.example:private-library:1.0'
                    implementation 'com.example:excluded-library:1.0'
                }
                def libraries = configurations.runtimeClasspath.incoming.artifactView { lenient = true }.files
                tasks.register('resolveDependencies') {
                    inputs.files(libraries)
                    doLast {
                        assert libraries.files*.name.sort() == ['private-library-1.0.jar', 'shared-library-1.0.jar']
                    }
                }
            '''
        }

        when:
        run 'resolveDependencies', '--offline'

        then:
        tasks {
            succeeded ':one:resolveDependencies', ':two:resolveDependencies'
        }
        !result.output.contains('micronautBuild.additionalRepositories')
    }

    void "additional repositories append to an explicit settings list in declaration order"() {
        given:
        settingsFile << '''
            plugins {
                id 'io.micronaut.build.shared.settings'
            }
            rootProject.name = 'explicit-repositories'
            micronautBuild.additionalRepositories { maven { url = uri('first') } }
            dependencyResolutionManagement.repositories.maven { url = uri('custom') }
            micronautBuild.additionalRepositories { maven { url = uri('second') } }
            gradle.settingsEvaluated {
                assert dependencyResolutionManagement.repositories*.url == [uri('custom'), uri('first'), uri('second')]
            }
        '''

        expect:
        run 'help'
    }

    void "project repositories replace the shared defaults and warn once per project"() {
        given:
        gradlePropertiesFile << "mavenCentralMirrorUrl=mirror-repo\n"
        writeMavenLibrary('private-repo', 'private-library')

        settingsFile << """
            plugins {
                id 'io.micronaut.build.shared.settings'
            }
            rootProject.name = 'project-repositories'
        """
        buildFile << """
            plugins {
                id 'java'
                id 'io.micronaut.build.internal.base'
            }

            repositories {
                maven {
                    name = 'FirstProjectRepository'
                    url = uri('first-project-repo')
                }
                maven {
                    name = 'Private'
                    url = uri('private-repo')
                }
            }
            dependencies {
                implementation 'com.example:private-library:1.0'
            }

            tasks.register('resolveDependencies') {
                doLast {
                    assert configurations.runtimeClasspath.singleFile.name == 'private-library-1.0.jar'
                    assert repositories*.url == [uri('first-project-repo'), uri('private-repo')]
                }
            }
        """

        when:
        run 'resolveDependencies'

        then:
        result.output.count("Project ':' declares dependency repositories") == 1
        outputContains 'micronautBuild.additionalRepositories { ... } in settings.gradle(.kts)'
    }

    private void writeMavenLibrary(String repository, String artifactId) {
        def artifact = "${repository}/com/example/${artifactId}/1.0/${artifactId}-1.0"
        file("${artifact}.pom").text = """
            <project>
                <modelVersion>4.0.0</modelVersion>
                <groupId>com.example</groupId>
                <artifactId>${artifactId}</artifactId>
                <version>1.0</version>
            </project>
        """
        new JarOutputStream(file("${artifact}.jar").newOutputStream()).close()
    }

    private void writeIncludedBuild(String name) {
        file("${name}/settings.gradle") << """
            pluginManagement {
                repositories {
                    gradlePluginPortal()
                    mavenCentral()
                }
            }

            rootProject.name = '${name}'

            dependencyResolutionManagement {
                repositories {
                    mavenCentral()
                }
            }
        """
        file("${name}/build.gradle") << """
            plugins {
                id 'groovy-gradle-plugin'
            }

            dependencies {
                implementation(providers.gradleProperty("micronaut-build-version").map { "io.micronaut.build.internal:micronaut-kotlin-build-plugins:\${it}" }.get())
            }
        """
    }
}
