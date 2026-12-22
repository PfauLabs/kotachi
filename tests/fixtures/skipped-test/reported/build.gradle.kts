plugins {
    kotlin("jvm") version "2.5.0"
    application
}
repositories { mavenCentral() }
dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testImplementation(kotlin("test"))
}
application { mainClass.set("demo.MainKt") }
