import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val signingPath = providers.environmentVariable("COAST_ANDROID_KEYSTORE_PATH")
val signingStorePassword = providers.environmentVariable("COAST_ANDROID_KEYSTORE_PASSWORD")
val signingAlias = providers.environmentVariable("COAST_ANDROID_KEY_ALIAS")
val signingKeyPassword = providers.environmentVariable("COAST_ANDROID_KEY_PASSWORD")
val stableSigningConfigured = listOf(signingPath, signingStorePassword, signingAlias, signingKeyPassword).all { it.isPresent }

val zhuqueFangsongVersion = "v0.212"
val zhuqueFangsongZipSha256 = "bb8b661a7643d2296a72d9d10530a00949419c4e527fb61783f73c2ba1a8c062"
val zhuqueFangsongZipUrl = "https://github.com/TrionesType/zhuque/releases/download/$zhuqueFangsongVersion/ZhuqueFangsong-$zhuqueFangsongVersion.zip"
val zhuqueFangsongTarget = layout.projectDirectory.file("src/main/res/font/zhuque_fangsong_regular.ttf")

val nanoOldSongVersion = "v1.3"
val nanoOldSongUrl = "https://github.com/Hansha2011/NanoOldSong/releases/download/$nanoOldSongVersion/NanoOldSongA-Regular.ttf"
val nanoOldSongTarget = layout.projectDirectory.file("src/main/res/font/nano_old_song_a_regular.ttf")

val chillHuoSongVersion = "HuoSongv1.000"
val chillHuoSongZipUrl = "https://github.com/Warren2060/ChillMovableType/releases/download/$chillHuoSongVersion/ChillHuoSong_F.zip"
val chillHuoSongTarget = layout.projectDirectory.file("src/main/res/font/chill_huo_song_regular.ttf")

// Explicit, debug-only offline trial; normal and regression defaults stay unchanged.
val offlineTrial = providers.gradleProperty("coastOfflineTrial").map { it == "true" }.orElse(false)
val restHomeValidation = providers.gradleProperty("coastRestHomeValidation").map { it == "true" }.orElse(false)
val restHomeAbis = providers.gradleProperty("coastRestHomeAbis").orElse("arm64-v8a,x86_64")
if (offlineTrial.get()) {
    check(!restHomeValidation.get() && !stableSigningConfigured) { "Trial and product validation/stable signing are mutually exclusive." }
    check(restHomeAbis.get() in setOf("arm64-v8a", "x86_64")) { "Trial requires one explicit ABI." }
}
val trialNoticeAssets = layout.buildDirectory.dir("generated/offline-trial-notices")

android {
    namespace = "com.elementeracoast.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.elementeracoast.app"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 34
        versionCode = 152
        versionName = "0.1.150"
        buildConfigField("boolean", "REST_HOME_OFFLINE_TRIAL", offlineTrial.get().toString())
        buildConfigField("String", "COAST_API_BASE_URL", if(offlineTrial.get()) "\"https://offline.invalid\"" else "\"https://app.elementeracoast.com\"")
        if(offlineTrial.get()) ndk { abiFilters.add(restHomeAbis.get()) }
        // Feature availability is on; each window must still explicitly authorize execution.
        // Build overrides remain available for diagnostic or restricted distributions.
        buildConfigField("boolean", "LOCAL_DREAM_EXECUTION_ENABLED", (!offlineTrial.get() && providers.gradleProperty("COAST_LOCAL_DREAM_EXECUTION_ENABLED").orElse("true").map { it.equals("true",ignoreCase=true) }.get()).toString())
        buildConfigField("boolean", "LOCAL_DREAM_PLAN_EXECUTION_ENABLED", (!offlineTrial.get() && providers.gradleProperty("COAST_LOCAL_DREAM_PLAN_EXECUTION_ENABLED").orElse("true").map { it.equals("true",ignoreCase=true) }.get()).toString())
    }

    signingConfigs {
        if(offlineTrial.get()){
            create("restHomeTrial"){
                storeFile=file(requireNotNull(providers.environmentVariable("COAST_TRIAL_KEYSTORE_PATH").orNull){"Dedicated trial test key required."})
                storePassword="android"
                keyAlias="resthome-trial"
                keyPassword="android"
            }
        }
        if (stableSigningConfigured) {
            create("coastStable") {
                storeFile = file(signingPath.get())
                storePassword = signingStorePassword.get()
                keyAlias = signingAlias.get()
                keyPassword = signingKeyPassword.get()
            }
        }
    }

    buildTypes {
        debug {
            if(offlineTrial.get()){
                applicationIdSuffix=".resthometrial"
                signingConfig=signingConfigs.getByName("restHomeTrial")
            }
            if (restHomeValidation.get()) {
                check(!stableSigningConfigured) { "Isolated validation cannot use stable signing." }
                applicationIdSuffix = ".resthomevalidation"
            }
            isMinifyEnabled = false
            if (stableSigningConfigured) signingConfig = signingConfigs.getByName("coastStable")
        }
        release {
            isMinifyEnabled = false
            if (stableSigningConfigured) signingConfig = signingConfigs.getByName("coastStable")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    if(offlineTrial.get()){
        sourceSets.getByName("debug").manifest.srcFile("src/offlineTrial/AndroidManifest.xml")
        sourceSets.getByName("debug").java.srcDir("src/offlineTrial/kotlin")
        sourceSets.getByName("debug").assets.srcDir("src/offlineTrial/assets")
        sourceSets.getByName("debug").assets.srcDir(trialNoticeAssets)
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        // Compress native libraries in the downloadable APK; Android extracts the matching ABI at install.
        // Preserve all upstream supported ABIs and the same signed package identity.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
    }
}

androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) {
    if(offlineTrial.get()) it.enable=false
}

fun sha256(file: File): String = MessageDigest.getInstance("SHA-256")
    .digest(file.readBytes())
    .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

fun downloadFile(url: String, target: File) {
    URI(url).toURL().openStream().use { input: InputStream -> target.outputStream().use { output: OutputStream -> input.copyTo(output) } }
}

fun installDirectFont(url: String, target: File, displayName: String) {
    target.parentFile.mkdirs()
    downloadFile(url, target)
    check(target.length() > 0L) { "$displayName TTF download was empty: $url" }
    println("Installed $displayName into ${target.relativeTo(projectDir)} sha256=${sha256(target)}")
}

fun installZipFont(url: String, target: File, displayName: String, expectedZipSha256: String? = null, selectEntry: (String) -> Boolean) {
    val workDir = layout.buildDirectory.dir("reading-fonts").get().asFile
    workDir.mkdirs()
    val zipFile = File(workDir, url.substringAfterLast('/'))
    downloadFile(url, zipFile)
    val digest = sha256(zipFile)
    if (expectedZipSha256 != null) check(digest == expectedZipSha256) { "$displayName zip SHA-256 mismatch: $digest" }
    target.parentFile.mkdirs()
    var copied = false
    val seenFontEntries = mutableListOf<String>()
    ZipInputStream(zipFile.inputStream()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name.substringAfterLast('/')
            val isFont = name.endsWith(".ttf", ignoreCase = true) || name.endsWith(".otf", ignoreCase = true)
            if (!entry.isDirectory && isFont) seenFontEntries += name
            if (!entry.isDirectory && !copied && selectEntry(name)) {
                target.outputStream().use { output -> zip.copyTo(output) }
                copied = true
            }
            zip.closeEntry()
        }
    }
    check(copied && target.length() > 0L) { "$displayName TTF/OTF was not found in $url; font entries=$seenFontEntries" }
    println("Installed $displayName into ${target.relativeTo(projectDir)} zipSha256=$digest fontSha256=${sha256(target)}")
}

val installReadingFonts by tasks.registering {
    description = "Download the three paper-reading fonts into Android resources."
    outputs.files(zhuqueFangsongTarget, nanoOldSongTarget, chillHuoSongTarget)
    doLast {
        installZipFont(zhuqueFangsongZipUrl, zhuqueFangsongTarget.asFile, "Zhuque Fangsong $zhuqueFangsongVersion", zhuqueFangsongZipSha256) { name ->
            name == "ZhuqueFangsong-Regular.ttf" || (name.contains("ZhuqueFangsong") && name.endsWith(".ttf", ignoreCase = true))
        }
        installDirectFont(nanoOldSongUrl, nanoOldSongTarget.asFile, "Nano Old Song A $nanoOldSongVersion")
                // Cmap glyph coverage is verified in CI before packaging.
        installZipFont(chillHuoSongZipUrl, chillHuoSongTarget.asFile, "Chill Huo Song $chillHuoSongVersion") { name ->
            val lower = name.lowercase()
            val isFont = lower.endsWith(".ttf") || lower.endsWith(".otf")
            isFont && !lower.contains("con")
        }
    }
}

tasks.matching { it.name in setOf("preBuild", "preDebugBuild", "preReleaseBuild") }.configureEach { dependsOn(installReadingFonts) }

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Report failing test messages and stack traces in CI, not just source line numbers.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showCauses = true
        showStackTraces = true
    }
}

/** Model assets are verified at build time, never fetched by the installed app. */
val coastEmbeddingAssets = layout.buildDirectory.dir("generated/coast-embedding-assets")
val coastEmbeddingRevision = "75c43b069aac4d136ba6bc1122f995fedcfd2781"
val coastEmbeddingFiles = mapOf(
    "onnx/model_quantized.onnx" to Pair("model.onnx", "15b717c382bcb518ba457b93ea6850ede7f4f1cd8937454aa06972366cd19bcc"),
    "vocab.txt" to Pair("vocab.txt", "45bbac6b341c319adc98a532532882e91a9cefc0329aa57bac9ae761c27b291c")
)
val prepareCoastEmbedding by tasks.registering {
    inputs.property("revision", coastEmbeddingRevision)
    inputs.property("files", coastEmbeddingFiles.toString())
    outputs.dir(coastEmbeddingAssets)
    doLast {
        val target = coastEmbeddingAssets.get().asFile.resolve("coast-embedding")
        target.mkdirs()
        fun digest(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    md.update(buffer, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        for ((remote, pair) in coastEmbeddingFiles) {
            val (name, expected) = pair
            val file = target.resolve(name)
            if (file.isFile && digest(file) == expected) continue
            val temp = target.resolve(name + ".tmp")
            try {
                val connection = URI("https://huggingface.co/Xenova/bge-small-zh-v1.5/resolve/$coastEmbeddingRevision/$remote").toURL().openConnection()
                connection.connectTimeout = 30000
                connection.readTimeout = 90000
                connection.setRequestProperty("User-Agent", "Coast-Android-build/1.0")
                connection.getInputStream().use { input -> temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var count = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        check(count <= 30_000_000) { "Embedding asset too large" }
                        output.write(buffer, 0, n)
                    }
                } }
                check(digest(temp) == expected) { "Embedding asset SHA256 mismatch: $name" }
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        }
    }
}
// Trial has no chat/memory inference entry point and does not package model weights.
if(!offlineTrial.get()){
    android.sourceSets.getByName("main").assets.srcDir(coastEmbeddingAssets)
    tasks.matching { it.name in setOf("preBuild", "preDebugBuild", "preReleaseBuild") }.configureEach {
        dependsOn(prepareCoastEmbedding)
    }
}

val restHomeRust = layout.projectDirectory.dir("src/main/resthome-rust")
val restHomeJni = layout.buildDirectory.dir("generated/rest-home-jni")
val prepareRestHomeNative by tasks.registering(Exec::class) {
    inputs.dir(restHomeRust)
    inputs.property("abis", restHomeAbis)
    outputs.dir(restHomeJni)
    doFirst { delete(restHomeJni.get().asFile) }
    commandLine("bash", restHomeRust.file("build-android.sh").asFile.absolutePath,
        restHomeRust.asFile.absolutePath, layout.buildDirectory.dir("rest-home-rust-work").get().asFile.absolutePath,
        restHomeJni.get().asFile.absolutePath, restHomeAbis.get())
}
android.sourceSets.getByName("main").jniLibs.srcDir(restHomeJni)
tasks.matching { it.name in setOf("preBuild", "preDebugBuild", "preReleaseBuild") }.configureEach {
    dependsOn(prepareRestHomeNative)
}

if(offlineTrial.get()){
    // Generate private-build notice evidence from the exact locked Rust and resolved
    // Android runtime archives. No APK or dependency bytes are written to CI logs.
    val prepareTrialNotices by tasks.registering {
        dependsOn(prepareRestHomeNative)
        outputs.dir(trialNoticeAssets)
        outputs.upToDateWhen { false }
        doLast {
            val artifacts=configurations.getByName("debugRuntimeClasspath").resolvedConfiguration.resolvedArtifacts
            val list=layout.buildDirectory.file("offline-trial-dependencies.tsv").get().asFile
            list.parentFile.mkdirs()
            list.writeText(artifacts.sortedBy { it.moduleVersion.id.toString() }.joinToString("\n"){a->
                listOf(a.moduleVersion.id.toString(),a.name,a.type,a.extension,a.classifier.orEmpty(),a.file.absolutePath).joinToString("\t")
            })
            project.exec {
                commandLine("python3",rootProject.file("validation/product-rest-home/trial-notices.py").absolutePath,
                    rootProject.projectDir.absolutePath,trialNoticeAssets.get().asFile.absolutePath,list.absolutePath,
                    gradle.gradleUserHomeDir.absolutePath,restHomeAbis.get())
            }
        }
    }
    tasks.matching { it.name=="preDebugBuild" }.configureEach { dependsOn(prepareTrialNotices) }
}
