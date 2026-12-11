import java.io.StringReader
import java.util.Properties

val rootProperties = providers.fileContents(layout.settingsDirectory.file("../gradle.properties"))
    .asText.map { contents -> Properties().apply { load(StringReader(contents)) } }

dependencyResolutionManagement {
    repositories {
        maven {
            name = providers.gradleProperty("mavenCentralMirrorName")
                .orElse(rootProperties.map { it.getProperty("mavenCentralMirrorName") })
                .get()
            url = uri(providers.gradleProperty("mavenCentralMirrorUrl")
                .orElse(rootProperties.map { it.getProperty("mavenCentralMirrorUrl") })
                .get())
        }
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
