package io.micronaut.build.scala

import io.micronaut.build.AbstractFunctionalTest

class ScalaPluginFunctionalTest extends AbstractFunctionalTest {

    def "compiles Scala beans with the versions of the catalog and runs their tests"() {
        given:
        settingsFile << """
            rootProject.name = 'test-suite-scala'
        """
        file("gradle/libs.versions.toml") << """
            [versions]
            scala = "3.9.0"
            micronaut-scala = "1.0.0-M3"
        """
        buildFile << """
            plugins {
                id 'io.micronaut.build.internal.scala'
            }

            repositories {
                mavenCentral()
            }

            dependencies {
                testImplementation 'io.micronaut:micronaut-context:5.2.26'
                testImplementation 'org.junit.jupiter:junit-jupiter:6.1.3'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher:6.1.3'
            }

            tasks.withType(Test).configureEach {
                useJUnitPlatform()
            }
        """
        file("src/test/scala/example/GreeterTest.scala") << '''
            package example

            import io.micronaut.context.ApplicationContext
            import jakarta.inject.Singleton
            import org.junit.jupiter.api.Assertions.assertEquals
            import org.junit.jupiter.api.Test

            @Singleton
            class Names:
              def name = "Scala"

            @Singleton
            class Greeter(names: Names):
              def greet = s"Hello ${names.name}"

            class GreeterTest:
              @Test
              def injectsScalaBeans(): Unit =
                val context = ApplicationContext.run()
                try assertEquals("Hello Scala", context.getBean(classOf[Greeter]).greet)
                finally context.close()
        '''

        when:
        run 'test'

        then:
        tasks {
            succeeded ':compileTestScala', ':test'
        }
    }
}
