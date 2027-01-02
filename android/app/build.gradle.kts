import java.util.zip.*
import org.objectweb.asm.*

plugins {
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.android.application)
}

val sgwConfig = providers.environmentVariable("MAIMAID_SGWCMAID")
    .orElse(providers.fileContents(rootProject.layout.projectDirectory.file("local-secrets/sgwcmaid.json")).asText)
    .orElse("{}")

val sdgaConfig = providers.environmentVariable("MAIMAID_SDGA")
    .orElse(providers.fileContents(rootProject.layout.projectDirectory.file("local-secrets/sdga.json")).asText)
    .orElse("{}")

fun gitValue(vararg arguments: String) = providers.exec {
    workingDir(rootProject.projectDir.parentFile)
    commandLine("git", *arguments)
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim() }

val rhymesBuildNumber = providers.environmentVariable("RHYMES_BUILD_NUMBER")
    .orElse(gitValue("rev-list", "--count", "HEAD"))
    .map { value ->
        value.toIntOrNull()?.takeIf { it > 0 }
            ?: error("Cannot determine versionCode. Use a full Git checkout or set RHYMES_BUILD_NUMBER to a positive integer.")
    }

android {
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    namespace = "org.rhythmeta.rhymes"
    androidResources { noCompress += "pack" }
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "org.rhythmeta.rhymes"
        minSdk = 29
        targetSdk = 37
        buildConfigField("String", "SGWCMAID_CONFIG", groovy.json.JsonOutput.toJson(sgwConfig.get()))
        buildConfigField("String", "SDGA_CONFIG", groovy.json.JsonOutput.toJson(sdgaConfig.get()))
        versionCode = rhymesBuildNumber.get()
        versionName = "1.0"
        buildConfigField("String", "BUILD_COMMIT", groovy.json.JsonOutput.toJson(
            providers.environmentVariable("GITHUB_SHA").orElse(gitValue("rev-parse", "HEAD")).get()
        ))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    splits {
        abi {
            isEnable = providers.gradleProperty("RHYMES_SPLIT_APKS").map(String::toBoolean).getOrElse(false)
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = false
        }
    }

    buildTypes {
        release {
            proguardFiles("scanner-rules.pro")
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

// Keep only Java bindings. Android's Ort loader ignores native path properties,
// so redirect just its loadLibrary calls to the verified private files.
val ortArchive = configurations.create("ortArchive") { isTransitive = false }
val ortBindings = layout.buildDirectory.file("generated/ort/bindings.jar")
val prepareOrt = tasks.register("prepareOrt") {
    inputs.files(ortArchive)
    outputs.file(ortBindings)
    doLast {
        val output = outputs.files.singleFile
        output.parentFile.mkdirs()
        ZipFile(inputs.files.singleFile).use { aar ->
            ZipInputStream(aar.getInputStream(aar.getEntry("classes.jar"))).use { input ->
                ZipOutputStream(output.outputStream()).use { jar ->
                    var redirects = 0
                    while (true) {
                        val entry = input.nextEntry ?: break
                        jar.putNextEntry(ZipEntry(entry.name))
                        if (entry.name != "ai/onnxruntime/OnnxRuntime.class") input.copyTo(jar)
                        else {
                            val writer = ClassWriter(0)
                            ClassReader(input.readBytes()).accept(object : ClassVisitor(Opcodes.ASM9, writer) {
                                override fun visitMethod(access: Int, name: String, descriptor: String,
                                    signature: String?, exceptions: Array<out String>?): MethodVisitor {
                                    val delegate = super.visitMethod(access, name, descriptor, signature, exceptions)
                                    return object : MethodVisitor(Opcodes.ASM9, delegate) {
                                        override fun visitMethodInsn(opcode: Int, owner: String, method: String, desc: String, itf: Boolean) {
                                            val redirect = owner == "java/lang/System" && method == "loadLibrary"
                                            if (redirect) redirects++
                                            super.visitMethodInsn(opcode, if (redirect) "org/rhythmeta/rhymes/OrtLoader" else owner, method, desc, itf)
                                        }
                                    }
                                }
                            }, 0)
                            jar.write(writer.toByteArray())
                        }
                        jar.closeEntry()
                    }
                    check(redirects > 0)
                }
            }
        }
    }
}

dependencies {
    implementation("com.googlecode.soundlibs:jorbis:0.0.17.4")
    implementation("org.jflac:jflac-codec:1.5.2")
    add("ortArchive", "com.microsoft.onnxruntime:onnxruntime-android:1.32.0@aar")
    implementation(files(ortBindings).builtBy(prepareOrt))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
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
    implementation("io.github.feice11:mochi-compose:0.8.8")
    implementation("io.github.feice11:mochi-icons:0.8.8")
    implementation("io.github.feice11:mochi-ios:0.8.8")
    implementation("io.github.feice11:mochi-nothing:0.8.8")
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

// SDGA places catalog: deployment data, injected as a build secret and never committed.
val sdgaAssets = layout.buildDirectory.dir("generated/sdga/assets")
val prepareSdgaAssets = tasks.register("prepareSdgaAssets") {
    val local = rootProject.file("local-secrets")
    val catalog = providers.environmentVariable("MAIMAID_SDGA_PLACES_FILE")
        .map { file(it) }.getOrElse(local.resolve("sdga_places.json"))
    val inlineCatalog = providers.environmentVariable("MAIMAID_SDGA_PLACES").orElse("")
    val output = sdgaAssets.get().asFile
    inputs.property("inlineCatalog", inlineCatalog)
    inputs.files(catalog)
    outputs.dir(output)
    doLast {
        output.mkdirs()
        output.resolve("sdga_places.json").writeText(inlineCatalog.get().ifBlank {
            if (catalog.isFile) catalog.readText() else "{}"
        })
    }
}
android.sourceSets.getByName("main").assets.directories.add(sdgaAssets.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(prepareSdgaAssets) }

val licenseAssets = layout.buildDirectory.dir("generated/licenses/assets")
val prepareLicenseAssets = tasks.register<Sync>("prepareLicenseAssets") {
    from(rootProject.file("..")) { include("LICENSE", "LICENSE.zh-CN") }
    into(licenseAssets.map { it.dir("licenses") })
}
android.sourceSets.getByName("main").assets.directories.add(licenseAssets.get().asFile.absolutePath)
tasks.named("preBuild").configure { dependsOn(prepareLicenseAssets) }
