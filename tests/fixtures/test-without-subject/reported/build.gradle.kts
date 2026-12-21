plugins {
    kotlin("jvm") version "2.5.0"
    application
}
repositories { mavenCentral() }
dependencies {
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    testImplementation(kotlin("test"))
}
application { mainClass.set("demo.MainKt") }
