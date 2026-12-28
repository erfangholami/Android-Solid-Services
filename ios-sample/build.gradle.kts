plugins {
    id("solidservices.base")
    id("org.jetbrains.kotlin.multiplatform")
}

// A sample app for iOS. Nobody publishes it. Open SolidSample.xcodeproj in Xcode to run it.
kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SampleKit"
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":auth"))
            implementation(project(":resources"))
        }
    }
}
