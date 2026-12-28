// The root project: the API reference of all artifacts, and the parts of the documentation that have a
// version in them.

plugins {
    id("org.jetbrains.dokka")
}

dokka {
    moduleName.set(Library.NAME)
}

// Puts the API reference where MkDocs expects it: mkdocs.yml has a link to api/index.html. Sync, not Copy,
// thus a removed declaration does not stay. Git ignores the output.
tasks.register<Sync>("dokkaToDocs") {
    description = "Generates the API reference into docs/api for the MkDocs site."
    group = "documentation"
    from(tasks.named("dokkaGeneratePublicationHtml"))
    into(layout.projectDirectory.dir("docs/api"))
}

// The version in the pages is the newest one in CHANGELOG.md. Thus the pages of a release name its version
// before the tag exists. The pages take the other lines of a dependency block from no file: with the BOM,
// only one line has a version.
//
// The files are in git, thus `mkdocs serve` works without Gradle.
tasks.register("docsIncludes") {
    description = "Writes the version into the parts that the pages of the MkDocs site include."
    group = "documentation"

    val changelog = layout.projectDirectory.file("CHANGELOG.md").asFile
    val includes = layout.projectDirectory.dir("docs/_includes")
    val group = Library.GROUP
    // Not the folder: it also has a file that a person writes, and Gradle removes old files from an output.
    val files = listOf("version.md", "version.toml", "bom.kts", "bom-multiplatform.kts").map { includes.file(it).asFile }

    inputs.file(changelog)
    outputs.files(files)

    doLast {
        val version = Regex("""^## \[(\d+\.\d+\.\d+)]""", RegexOption.MULTILINE)
            .find(changelog.readText())
            ?.groupValues?.get(1)
            ?: error("CHANGELOG.md names no version")
        val lines = listOf(
            version,
            "solidservices = \"$version\"",
            "implementation(platform(\"$group:bom:$version\"))",
            "implementation(project.dependencies.platform(\"$group:bom:$version\"))",
        )
        files.zip(lines).forEach { (file, line) -> file.writeText("$line\n") }
    }
}
