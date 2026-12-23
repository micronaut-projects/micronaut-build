package io.micronaut.build.scala

import io.micronaut.build.AbstractFunctionalTest

class ScalaPluginFunctionalTest extends AbstractFunctionalTest {

    // Maven Central limits the requests of CI, so the builds of the tests use the mirror of this build first
    private static final String REPOSITORIES = """
        repositories {
            maven { url = uri('${mirrorUrl()}') }
            mavenCentral()
        }
    """

    private static String mirrorUrl() {
        def rootProperties = new Properties()
        new File('../gradle.properties').withReader('UTF-8') { rootProperties.load(it) }
        rootProperties.getProperty('mavenCentralMirrorUrl')
    }

    def "compiles Scala beans which use Java classes of the same source set, with the versions of the catalog, and runs their tests"() {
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

            $REPOSITORIES

            dependencies {
                testImplementation 'io.micronaut:micronaut-context:5.2.26'
                testImplementation 'org.junit.jupiter:junit-jupiter:6.1.3'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher:6.1.3'
            }

            tasks.withType(Test).configureEach {
                useJUnitPlatform()
            }
        """
        file("src/test/java/example/Greeting.java") << '''
            package example;

            public class Greeting {
                public static String of(String name) {
                    return "Hello " + name;
                }
            }
        '''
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
              def greet = Greeting.of(names.name)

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

    def "runs the visitor of a processor in the same build, and gives Scala sources the compile classpath of Java sources"() {
        given:
        settingsFile << '''
            rootProject.name = 'test-suite-scala'
            include 'processor', 'processor-support', 'library', 'library-support', 'signatures'
        '''
        file("gradle/libs.versions.toml") << '''
            [versions]
            scala = "3.9.0"
            micronaut-scala = "1.0.0-M3"
        '''
        buildFile << '''
            plugins {
                id 'io.micronaut.build.internal.scala'
            }

            allprojects {
                REPOSITORIES
            }

            dependencies {
                testScalaAnnotationProcessor project(':processor')
                testImplementation project(':library')
                // JUnit loads the classes of the test, which are compiled against the compile-only API of the library
                testRuntimeOnly project(':signatures')
                testImplementation 'io.micronaut:micronaut-context:5.2.26'
                testImplementation 'org.junit.jupiter:junit-jupiter:6.1.3'
                testRuntimeOnly 'org.junit.platform:junit-platform-launcher:6.1.3'
            }

            tasks.withType(Test).configureEach {
                useJUnitPlatform()
            }

            def scalaClasspath = tasks.named('compileTestScala').map { it.classpath }
            tasks.register('checkClasspath') {
                inputs.files(scalaClasspath)
                doLast {
                    def paths = inputs.files*.path
                    assert paths.any { it.contains('processor-support') }
                    assert !paths.any { it.contains('library-support') }
                }
            }
        '''.replace('REPOSITORIES', REPOSITORIES)
        file("signatures/build.gradle") << "plugins { id 'java-library' }"
        file("signatures/src/main/java/signatures/Signature.java") << 'package signatures; public interface Signature { }'
        file("library-support/build.gradle") << "plugins { id 'java-library' }"
        file("library/build.gradle") << '''
            plugins {
                id 'java-library'
            }

            dependencies {
                compileOnlyApi project(':signatures')
                runtimeOnly project(':library-support')
            }
        '''
        file("processor-support/build.gradle") << "plugins { id 'java-library' }"
        file("processor-support/src/main/java/support/Beans.java") << '''
            package support;

            public class Beans {
                public static final Beans INSTANCE = new Beans();

                public boolean isBean(String name) {
                    return name.equals("example.Unannotated");
                }
            }
        '''
        file("processor/build.gradle") << '''
            plugins {
                id 'java-library'
            }

            dependencies {
                compileOnly 'io.micronaut:micronaut-core-processor:5.2.26'
                implementation project(':processor-support')
            }
        '''
        file("processor/src/main/java/processor/BeanVisitor.java") << '''
            package processor;

            import io.micronaut.inject.ast.ClassElement;
            import io.micronaut.inject.visitor.TypeElementVisitor;
            import io.micronaut.inject.visitor.VisitorContext;
            import support.Beans;

            public class BeanVisitor implements TypeElementVisitor<Object, Object> {
                @Override
                public void visitClass(ClassElement element, VisitorContext context) {
                    if (Beans.INSTANCE.isBean(element.getName())) {
                        element.annotate("jakarta.inject.Singleton");
                    }
                }
            }
        '''
        file("processor/src/main/resources/META-INF/services/io.micronaut.inject.visitor.TypeElementVisitor") << 'processor.BeanVisitor'
        file("src/test/scala/example/VisitorTest.scala") << '''
            package example

            import io.micronaut.context.ApplicationContext
            import org.junit.jupiter.api.Assertions.assertTrue
            import org.junit.jupiter.api.Test
            import signatures.Signature

            class Unannotated

            trait UsesCompileOnlyApi:
              def signature: Signature

            class VisitorTest:
              @Test
              def theVisitorMakesTheClassABean(): Unit =
                val context = ApplicationContext.run()
                try assertTrue(context.containsBean(classOf[Unannotated]))
                finally context.close()
        '''

        when:
        run 'test', 'checkClasspath'

        then:
        tasks {
            succeeded ':compileTestScala', ':test', ':checkClasspath'
        }
    }
}
