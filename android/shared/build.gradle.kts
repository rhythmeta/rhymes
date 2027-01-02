plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
}

// Compile the same playfield and cue planner for iOS. The Metal canvas supplies
// the drawing primitives, and the player header is a native SwiftUI overlay.
val iosOngekiSources = tasks.register<Sync>("iosOngekiSources") {
    from(project(":app").projectDir.resolve("src/main/java/org/rhythmeta/rhymes/preview/ongeki"))
    include("OngekiRenderer.kt", "OngekiSounds.kt")
    filter { line: String ->
        when (line.trim()) {
            "import android.graphics.*", "val header = OngekiHeader(data, art)" -> null
            else -> line
        }
    }
    into(layout.buildDirectory.dir("generated/ongeki/iosMain"))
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
        iosMain { kotlin.srcDir(iosOngekiSources) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
