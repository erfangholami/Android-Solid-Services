// For each project: its group, its version, and the checks of the code style.

plugins {
    id("com.diffplug.spotless")
    id("io.gitlab.arturbosch.detekt")
}

group = Library.GROUP
version = if (project == rootProject) versionFromGit() else rootProject.version

val ktlint = catalog.version("ktlint")
val editorConfig = rootProject.file(".editorconfig").absolutePath

spotless {
    kotlin {
        target("src/**/*.kt")
        targetExclude("**/build/**")
        ktlint(ktlint).setEditorConfigPath(editorConfig)
    }
    kotlinGradle {
        target("*.gradle.kts")
        ktlint(ktlint).setEditorConfigPath(editorConfig)
    }
}

detekt {
    config.setFrom(rootProject.files("config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    parallel = true
    basePath = rootProject.projectDir.absolutePath
    // Detekt knows only the source directories of a JVM or Android project.
    source.setFrom(fileTree("src") { include("**/*.kt") })
    // The findings that were there before are in this file. Thus only a new one stops the build.
    baseline = file("detekt-baseline.xml")
}

tasks.withType<io.gitlab.arturbosch.detekt.Detekt>().configureEach {
    jvmTarget = Library.JAVA.toString()
    reports {
        sarif.required.set(true)
        html.required.set(true)
        xml.required.set(false)
        txt.required.set(false)
        md.required.set(false)
    }
}
