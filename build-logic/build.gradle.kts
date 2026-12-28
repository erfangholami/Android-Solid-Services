plugins {
    `kotlin-dsl`
}

// The build scripts of the modules name these plugins without a version. The version catalog has it.
fun plugin(plugin: Provider<PluginDependency>): Provider<String> =
    plugin.map { "${it.pluginId}:${it.pluginId}.gradle.plugin:${it.version}" }

dependencies {
    implementation(plugin(libs.plugins.jetbrains.kotlin.multiplatform))
    implementation(plugin(libs.plugins.jetbrains.kotlin.parcelize))
    implementation(plugin(libs.plugins.jetbrains.kotlin.serialization))
    implementation(plugin(libs.plugins.jetbrains.kotlin.compose.compiler))
    implementation(plugin(libs.plugins.android.library))
    implementation(plugin(libs.plugins.android.kotlin.multiplatform.library))
    implementation(plugin(libs.plugins.android.lint))
    implementation(plugin(libs.plugins.vanniktech.maven.publish))
    implementation(plugin(libs.plugins.jetbrains.dokka))
    implementation(plugin(libs.plugins.diffplug.spotless))
    implementation(plugin(libs.plugins.detekt))
}
