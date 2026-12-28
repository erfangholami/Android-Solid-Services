import com.vanniktech.maven.publish.JavaPlatform

plugins {
    `java-platform`
    id("solidservices.base")
    id("solidservices.publication")
}

description = "The versions of all artifacts of Solid Services, for Gradle's platform()."

mavenPublishing {
    configure(JavaPlatform())
}

val notPublished = setOf("bom", "testing", "ios-sample")

dependencies {
    constraints {
        rootProject.subprojects
            .filter { it.name !in notPublished }
            .forEach { api(it) }
    }
}
