package io.micronaut.build.scala

import io.micronaut.build.MicronautBuildExtension
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.tasks.scala.ScalaCompile
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

class MicronautScalaPluginSpec extends Specification {

    def "adds the Scala library, the compiler plugin and the runtime support"() {
        given:
        def project = projectWith(scalaVersion: "3.9.0", micronautScalaVersion: "1.0.0-M3")

        expect:
        dependencies(project, "implementation") == ["org.scala-lang:scala3-library_3:3.9.0"]
        dependencies(project, "scalaCompilerPlugins") == ["io.micronaut.scala:micronaut-inject-scala_3.9.0:1.0.0-M3"]
        dependencies(project, "runtimeOnly") == ["io.micronaut.scala:micronaut-runtime-scala:1.0.0-M3"]
        project.extensions.getByName("scala").scalaVersion.get() == "3.9.0"
    }

    def "the versions can be changed in the extension"() {
        given:
        def project = projectWith(scalaVersion: "3.9.0", micronautScalaVersion: "1.0.0-M3")

        when:
        scalaExtension(project).scalaVersion.set("3.3.9")
        scalaExtension(project).micronautScalaVersion.set("1.0.0")

        then:
        dependencies(project, "implementation") == ["org.scala-lang:scala3-library_3:3.3.9"]
        dependencies(project, "scalaCompilerPlugins") == ["io.micronaut.scala:micronaut-inject-scala_3.3.9:1.0.0"]
        dependencies(project, "runtimeOnly") == ["io.micronaut.scala:micronaut-runtime-scala:1.0.0"]
    }

    def "no Micronaut dependency is added without a Micronaut Scala version"() {
        given:
        def project = projectWith(scalaVersion: "3.9.0")

        expect:
        dependencies(project, "implementation") == ["org.scala-lang:scala3-library_3:3.9.0"]
        dependencies(project, "scalaCompilerPlugins") == []
        dependencies(project, "runtimeOnly") == []
    }

    def "compiles for the Java version of the build with the java.compiler module"() {
        given:
        def project = projectWith(scalaVersion: "3.9.0", micronautScalaVersion: "1.0.0-M3")
        project.extensions.getByType(MicronautBuildExtension).javaVersion.set(25)

        when:
        (project as ProjectInternal).evaluate()

        then:
        ["compileScala", "compileTestScala"].every {
            def task = project.tasks.named(it, ScalaCompile).get()
            task.options.release.get() == 25 &&
                "-release:25" in task.scalaCompileOptions.additionalParameters &&
                "--add-modules=java.compiler" in task.scalaCompileOptions.forkOptions.jvmArgs
        }
    }

    private static Project projectWith(Map<String, String> versions) {
        def project = ProjectBuilder.builder().build()
        versions.each { name, version -> project.extensions.extraProperties.set(name, version) }
        project.pluginManager.apply(MicronautScalaPlugin)
        project
    }

    private static MicronautScalaExtension scalaExtension(Project project) {
        (project.extensions.getByType(MicronautBuildExtension) as ExtensionAware).extensions.getByType(MicronautScalaExtension)
    }

    private static List<String> dependencies(Project project, String configuration) {
        project.configurations.getByName(configuration).dependencies.collect { "$it.group:$it.name:$it.version".toString() }
    }
}
