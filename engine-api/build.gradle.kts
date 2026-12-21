import com.vanniktech.maven.publish.JavaLibrary
import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.SourcesJar

// The types the Gradle plugin and the analyzer share. Plain Java, so the plugin, which runs on
// Gradle's Kotlin, and the analyzer, which brings its own, load the same classes without either stdlib.
plugins {
    `java-library`
    id("kotachi.maven-publish")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.named<Javadoc>("javadoc") {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}

mavenPublishing {
    configure(JavaLibrary(javadocJar = JavadocJar.Javadoc(), sourcesJar = SourcesJar.Sources()))
    pom {
        name.set("kotachi-engine-api")
        description.set("Plain Java API types shared between the kotachi Gradle plugin and analyzer.")
    }
}
