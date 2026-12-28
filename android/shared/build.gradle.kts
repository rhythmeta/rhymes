plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "org.rhythmeta.rhymes.shared"
        compileSdk = 37
        minSdk = 29
        withHostTest { }
    }
    iosArm64()
    iosSimulatorArm64()
    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    sourceSets {
        commonMain.dependencies {
            api(libs.coroutines.core)
            implementation(libs.ktor.client.core)
            implementation(libs.okio)
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.13.0")
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            implementation("com.squareup.okhttp3:okhttp:4.12.0")
        }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
