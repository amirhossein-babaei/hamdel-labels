import java.net.URI
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing is read from a keystore.properties file OUTSIDE the repository.
// Path is given with -PhamdelKeyProps=/path/to/keystore.properties (never commit keys).
val keyPropsPath = (project.findProperty("hamdelKeyProps") as String?) ?: System.getenv("HAMDEL_KEY_PROPS")
val keyProps = Properties().apply {
    if (keyPropsPath != null && file(keyPropsPath).exists()) file(keyPropsPath).inputStream().use { load(it) }
}

// Version: one source of truth in android/version.properties (override with -PhamdelVersion=x.y.z).
// versionCode = major*10000 + minor*100 + patch, so it always grows and every release installs over the last one.
val versionProps = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val appVersionName = (project.findProperty("hamdelVersion") as String?) ?: versionProps.getProperty("versionName")
// Test builds for testers (-PhamdelTestBuild=true) get their own application id, org.hamdel.labels.test, so they install
// NEXT TO the real app (never over it, never in its way) and can be signed with any key. Releases never set this.
val testBuild = (project.findProperty("hamdelTestBuild") as String?) == "true"
val appVersionCode = appVersionName.split(".").map { it.toInt() }.let { (ma, mi, pa) ->
    require(mi < 100 && pa < 100) { "minor and patch must be below 100" }
    ma * 10000 + mi * 100 + pa
}

// Game mode text recognition (automatic layer and "Read the screen"), on the phone only:
//  tesseract (default): Tesseract4Android (Apache-2.0) + the "fast" Persian and English models bundled as assets
//                       (src/ocrTesseract). Free software, offline, Persian and English.
//  mlkit: Google ML Kit (bundled model, offline, Latin script only; not free software) from src/ocrMlkit.
//  none:  no recognizer (smallest APK; place labels and the screen grid still work).
val ocrEngine = (project.findProperty("hamdelOcr") as String?) ?: "tesseract"
require(ocrEngine in setOf("tesseract", "mlkit", "none")) { "hamdelOcr must be tesseract, mlkit or none" }

// The GitHub repository (owner/name), from the single project config file at the repository root.
@Suppress("UNCHECKED_CAST")
val projectRepo: String = (groovy.json.JsonSlurper().parse(rootProject.file("../project.json")) as Map<String, Any>)["repo"] as String

android {
    namespace = "org.hamdel.labels"
    compileSdk = 36

    defaultConfig {
        // NEVER change: a different application id is a different app and cannot upgrade the old one.
        applicationId = "org.hamdel.labels"
        minSdk = 24
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        if (testBuild) { applicationIdSuffix = ".test"; versionNameSuffix = "-test" }
        buildConfigField("String", "PROJECT_REPO", "\"$projectRepo\"")
    }

    signingConfigs {
        if (keyProps.isNotEmpty()) {
            create("hamdel") {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keyProps.isNotEmpty()) signingConfig = signingConfigs.getByName("hamdel")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = false; buildConfig = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    lint { abortOnError = false }
    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1")
        // Tesseract's native libraries are stored compressed (a smaller download; Android unpacks them on install).
        jniLibs.useLegacyPackaging = true
    }
    if (ocrEngine == "tesseract") {
        // 64-bit and 32-bit ARM phones, plus x86_64 emulators / Chromebooks (32-bit x86 left out to keep the APK small).
        defaultConfig.ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
}

// Tesseract models (game mode OCR), from tesseract-ocr/tessdata_fast at a fixed commit, checked by SHA-256 and
// bundled as assets/tessdata. A folder with the same files can be given with -PhamdelTessdata=/path (no download).
val tessdataCommit = "87416418657359cb625c412a48b6e1d6d41c29bd"
val tessdataFiles = mapOf(
    "fas.traineddata" to "db1c0a91208aff00d3cf1ed2c1d23f76419afd5f024688b4f71adc3f2ce4a505",
    "eng.traineddata" to "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2",
)
val tessdataOut = layout.buildDirectory.dir("generated/tessdata-assets").get().asFile
val fetchTessdata = tasks.register("fetchTessdata") {
    outputs.dir(tessdataOut)
    val localDir = (project.findProperty("hamdelTessdata") as String?) ?: System.getenv("HAMDEL_TESSDATA")
    doLast {
        val dir = File(tessdataOut, "tessdata").apply { mkdirs() }
        for ((name, sha) in tessdataFiles) {
            val dest = File(dir, name)
            fun ok(f: File) = f.isFile && MessageDigest.getInstance("SHA-256").digest(f.readBytes())
                .joinToString("") { "%02x".format(it) } == sha
            if (ok(dest)) continue
            if (localDir != null) file("$localDir/$name").copyTo(dest, overwrite = true)
            else URI("https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/$tessdataCommit/$name").toURL()
                .openStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
            if (!ok(dest)) { dest.delete(); throw GradleException("$name: SHA-256 does not match") }
        }
    }
}

// Third-party licences (THIRD_PARTY_NOTICES.md at the repository root), bundled for About > Licences.
val noticesOut = layout.buildDirectory.dir("generated/notices-assets").get().asFile
val copyNotices = tasks.register<Copy>("copyNotices") {
    from(rootProject.file("../THIRD_PARTY_NOTICES.md"))
    into(noticesOut)
}
android.sourceSets.getByName("main").assets.srcDir(noticesOut)

// Release notes of this version, bundled in the APK for the "What's new" screen when GitHub cannot be reached.
// Single source: docs/release-notes/<version>.md at the repository root (also the GitHub release text).
val notesOut = layout.buildDirectory.dir("generated/release-notes-assets").get().asFile
val copyReleaseNotes = tasks.register<Copy>("copyReleaseNotes") {
    from(rootProject.file("../docs/release-notes")) { include("$appVersionName.md") }
    into(File(notesOut, "release-notes"))
}
android.sourceSets.getByName("main").assets.srcDir(notesOut)
if (ocrEngine == "mlkit") android.sourceSets.getByName("main").java.srcDir("src/ocrMlkit/java")
if (ocrEngine == "tesseract") {
    android.sourceSets.getByName("main").java.srcDir("src/ocrTesseract/java")
    android.sourceSets.getByName("main").assets.srcDir(tessdataOut)
}
tasks.named("preBuild") { dependsOn(copyReleaseNotes, copyNotices); if (ocrEngine == "tesseract") dependsOn(fetchTessdata) }

// Robolectric normally downloads its Android jars. On machines without direct internet, put them in a folder
// and set ROBOLECTRIC_DEPS=/that/folder (Robolectric then runs offline).
tasks.withType<Test>().configureEach {
    System.getenv("ROBOLECTRIC_DEPS")?.let { dir ->
        systemProperty("robolectric.offline", "true")
        systemProperty("robolectric.dependency.dir", dir)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.activity:activity-ktx:1.9.3")
    // ExploreByTouchHelper: the game layer's items are virtual children of one view (GameSurface.kt).
    implementation("androidx.customview:customview:1.1.0")
    if (ocrEngine == "mlkit") implementation("com.google.mlkit:text-recognition:16.0.1")
    if (ocrEngine == "tesseract") implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.test.espresso:espresso-core:3.6.1")
    testImplementation("com.android.tools.build:apksig:8.7.3")
    testImplementation("com.google.android.apps.common.testing.accessibility.framework:accessibility-test-framework:4.1.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-accessibility:3.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
