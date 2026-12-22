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
val appVersionCode = appVersionName.split(".").map { it.toInt() }.let { (ma, mi, pa) ->
    require(mi < 100 && pa < 100) { "minor and patch must be below 100" }
    ma * 10000 + mi * 100 + pa
}

// Game mode "Read the screen": no text recognizer in the default (free, offline-only) build.
// -PhamdelOcr=mlkit adds Google ML Kit text recognition (bundled model, offline, Latin script only; not free
// software, so not for F-Droid-style builds) from src/ocrMlkit. See README.
val ocrEngine = (project.findProperty("hamdelOcr") as String?) ?: "none"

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
    packaging { resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/AL2.0", "META-INF/LGPL2.1") }
}

// Release notes of this version, bundled in the APK for the "What's new" screen when GitHub cannot be reached.
// Single source: docs/release-notes/<version>.md at the repository root (also the GitHub release text).
val notesOut = layout.buildDirectory.dir("generated/release-notes-assets").get().asFile
val copyReleaseNotes = tasks.register<Copy>("copyReleaseNotes") {
    from(rootProject.file("../docs/release-notes")) { include("$appVersionName.md") }
    into(File(notesOut, "release-notes"))
}
android.sourceSets.getByName("main").assets.srcDir(notesOut)
if (ocrEngine == "mlkit") android.sourceSets.getByName("main").java.srcDir("src/ocrMlkit/java")
tasks.named("preBuild") { dependsOn(copyReleaseNotes) }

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
    if (ocrEngine == "mlkit") implementation("com.google.mlkit:text-recognition:16.0.1")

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
