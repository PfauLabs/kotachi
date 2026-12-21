// Published with the classes of `:core` in its own jar: they are its users' API. Those of `:internal` are not.
plugins {
    kotlin("jvm")
    `maven-publish`
}
dependencies {
    compileOnly(project(":core"))
    implementation(project(":internal"))
}
tasks.jar { from(project(":core").sourceSets.main.map { it.output }) }
