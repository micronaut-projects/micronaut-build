plugins {
    id("java-gradle-plugin")
    `kotlin-dsl`
}

dependencies {
    implementation(libs.testlogger.plugin)
    implementation(libs.nexus.publish.plugin)
}
