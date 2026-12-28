```kotlin title="build.gradle.kts"
kotlin {
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation("com.erfangholami.androidsolidservices:api:0.8.1")
        }
    }
}
```
