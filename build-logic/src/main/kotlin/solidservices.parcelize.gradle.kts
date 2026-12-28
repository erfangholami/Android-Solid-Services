// A multiplatform module with models that cross a process border on Android.

plugins {
    // Parcelize works only when it comes after the Android plugin.
    id("solidservices.multiplatform")
    id("org.jetbrains.kotlin.plugin.parcelize")
}

kotlin {
    android {
        lint {
            // Lint knows only the annotation of Android. The tests of the parcels in `ipc` find a class
            // without a CREATOR.
            disable += "ParcelCreator"
        }
    }

    compilerOptions {
        // The common models have an annotation of their own, because kotlinx.parcelize exists only on
        // Android.
        freeCompilerArgs.addAll(
            "-P",
            "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=${Library.GROUP}.core.parcel.CommonParcelize",
        )
    }
}
