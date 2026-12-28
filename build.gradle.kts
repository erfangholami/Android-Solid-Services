// What the modules have in common is in build-logic/.
plugins {
    id("solidservices.base")
    id("solidservices.documentation")
}

val notPublished = setOf("bom", "testing", "ios-sample")

dependencies {
    // The API reference of all artifacts in one site: ./gradlew dokkaGeneratePublicationHtml
    subprojects.filter { it.name !in notPublished }.forEach { dokka(it) }
}
