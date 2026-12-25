plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.allopen") version "2.5.0"
    application
}
repositories { mavenCentral() }
dependencies {
    testImplementation(kotlin("test"))
}
allOpen { annotation("demo.Service") }
application { mainClass.set("demo.MainKt") }
