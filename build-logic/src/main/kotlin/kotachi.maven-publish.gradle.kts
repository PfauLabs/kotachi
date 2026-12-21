// Shared Maven Central publishing settings for kotachi's analyzer modules.
plugins {
    id("com.vanniktech.maven.publish")
}

val signPublications = providers.gradleProperty("signingInMemoryKey").isPresent ||
    providers.gradleProperty("signing.keyId").isPresent ||
    providers.gradleProperty("kotachi.sign").map { it.toBoolean() }.getOrElse(false)

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    if (signPublications) {
        signAllPublications()
    }

    coordinates(project.group.toString(), "kotachi-${project.name}", project.version.toString())

    pom {
        inceptionYear.set("2026")
        url.set("https://github.com/PfauLabs/kotachi")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/licenses/MIT")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("pfaulabs")
                name.set("Pfau Labs")
                url.set("https://github.com/PfauLabs")
            }
        }
        scm {
            url.set("https://github.com/PfauLabs/kotachi")
            connection.set("scm:git:https://github.com/PfauLabs/kotachi.git")
            developerConnection.set("scm:git:ssh://git@github.com/PfauLabs/kotachi.git")
        }
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// Local repository used by :kotachi-gradle-plugin functional tests to exercise real Maven resolution.
publishing {
    repositories {
        maven {
            name = "testRepo"
            url = uri(isolated.rootProject.projectDirectory.dir("build/test-maven-repo"))
        }
    }
}
