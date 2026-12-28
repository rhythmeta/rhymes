plugins {
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.android.application)
}

val sgwConfig = providers.environmentVariable("MAIMAID_SGWCMAID")
    .orElse(providers.fileContents(rootProject.layout.projectDirectory.file("local-secrets/sgwcmaid.json")).asText)
    .orElse("{}")

android {
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    namespace = "org.rhythmeta.rhymes"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "org.rhythmeta.rhymes"
        minSdk = 29
        targetSdk = 37
        buildConfigField("String", "SGWCMAID_CONFIG", groovy.json.JsonOutput.toJson(sgwConfig.get()))
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":shared"))
    implementation("com.google.zxing:core:3.5.3")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.browser:browser:1.10.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("io.github.feice11:mochi-compose:0.8.1")
    implementation("io.github.feice11:mochi-icons:0.8.1")
    implementation("io.github.feice11:mochi-ios:0.8.1")
    implementation("io.github.feice11:mochi-nothing:0.8.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}

// Keep deployment files out of source control. Only the cabinet catalog is copied into assets.
val sgwAssets = layout.buildDirectory.dir("generated/sgwcmaid/assets")
val prepareSgwAssets = tasks.register("prepareSgwAssets") {
    val local = rootProject.file("local-secrets")
    val catalog = providers.environmentVariable("MAIMAID_KEYCHIPS_FILE")
        .map { file(it) }.getOrElse(local.resolve("keychips.json"))
    val inlineCatalog = providers.environmentVariable("MAIMAID_KEYCHIPS").orElse("")
    val output = sgwAssets.get().asFile
    inputs.property("inlineCatalog", inlineCatalog)
    inputs.files(catalog)
    outputs.dir(output)
    doLast {
        output.mkdirs()
        output.resolve("sgwcmaid.json").delete()
        output.resolve("keychips.json").writeText(inlineCatalog.get().ifBlank {
            if (catalog.isFile) catalog.readText() else "{}"
        })
    }
}
android.sourceSets.getByName("main").assets.directories.add(sgwAssets.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(prepareSgwAssets) }
