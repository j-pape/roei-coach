import java.net.URI
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/**
 * Fetches a MediaPipe model (pose_landmarker_full and _heavy, Apache 2.0), like lab/scripts/fetch-models.mjs: from the official Google storage,
 * with a SHA-256 check, and not in git (see .gitignore: app/build/). The file ends up as an asset in the APK (`models/`).
 */
abstract class FetchPoseModel : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val fileName: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val dir = outputDir.get().asFile.resolve("models").apply { mkdirs() }
        val target = dir.resolve(fileName.get())
        fun hash(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
        if (target.exists() && hash(target.readBytes()) == sha256.get()) return
        val bytes = URI(url.get()).toURL().openStream().use { it.readBytes() }
        val actual = hash(bytes)
        check(actual == sha256.get()) { "SHA-256 of ${url.get()} does not match (expected ${sha256.get()}, got $actual)" }
        target.writeBytes(bytes)
    }
}

// full: live mode and finding people; heavy: analysis of recorded video (see PoseModel.kt/PoseRunner.kt and docs/analyse-algoritmes.md)
val fetchPoseModelFull = tasks.register<FetchPoseModel>("fetchPoseModelFull") {
    url.set("https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_full/float16/1/pose_landmarker_full.task")
    sha256.set("5134a3aad27a58b93da0088d431f366da362b44e3ccfbe3462b3827a839011b1")
    fileName.set("pose_landmarker_full.task")
    outputDir.set(layout.buildDirectory.dir("generated/poseModelFull"))
}
val fetchPoseModelHeavy = tasks.register<FetchPoseModel>("fetchPoseModelHeavy") {
    url.set("https://storage.googleapis.com/mediapipe-models/pose_landmarker/pose_landmarker_heavy/float16/1/pose_landmarker_heavy.task")
    sha256.set("64437af838a65d18e5ba7a0d39b465540069bc8aae8308de3e318aad31fcbc7b")
    fileName.set("pose_landmarker_heavy.task")
    outputDir.set(layout.buildDirectory.dir("generated/poseModelHeavy"))
}

android {
    namespace = "nl.roeicoach"
    compileSdk {
        version = release(37) { minorApiLevel = 1 } // Android 17 (API 37.1); the Compose 1.13 libraries require at least 37.1
    }

    defaultConfig {
        applicationId = "nl.roeicoach"
        minSdk = 29 // Android 10
        targetSdk = 37 // Android 17
        versionName = "0.8.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" // only the PDF render test on the emulator in the CI (.github/workflows/android-pdf.yml)
        // versionCode follows from versionName (see docs/play-store/release-bouwen.md): major*1.000.000 + minor*10.000 + patch*100 + rebuild (-PversionBuild=N, 0-99)
        versionCode = versionName!!.split(".").map { it.toInt() }.let { (ma, mi, pa) -> ma * 1_000_000 + mi * 10_000 + pa * 100 } +
            ((project.findProperty("versionBuild") as String?)?.toInt() ?: 0)
        // build time for the analysis info (the git hash is not available in the Docker build: only android/ is mounted)
        buildConfigField("String", "BUILD_TIME", "\"" + ZonedDateTime.now(ZoneId.of("Europe/Amsterdam")).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) + "\"")
    }

    // Signing: never in git. Source: android/keystore.properties (gitignored; storeFile, storePassword, keyAlias, keyPassword)
    // or the environment variables ROEI_KEYSTORE_FILE, ROEI_KEYSTORE_PASSWORD, ROEI_KEY_ALIAS, ROEI_KEY_PASSWORD. Without either, the release build is not signed.
    val keystoreProps = Properties().apply { rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
    fun signingValue(prop: String, env: String): String? = System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)?.takeIf { it.isNotBlank() }
    val releaseStoreFile = signingValue("storeFile", "ROEI_KEYSTORE_FILE")
    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("storePassword", "ROEI_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "ROEI_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "ROEI_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // the model is already a compressed FlatBuffer file and must be mappable as an asset
    androidResources {
        noCompress += "task"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    // the golden input of :core (raw landmarks of J06/J07) also serves the storage tests
    sourceSets.getByName("test").resources.srcDir("../core/src/test/resources")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchPoseModelFull, FetchPoseModel::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(fetchPoseModelHeavy, FetchPoseModel::outputDir)
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":storage")) // Room KMP database, Okio file storage and the session storage (phase 9b-5)
    implementation(project(":shared")) // shared Compose screens (phase 9b); for now only visible through a debug entry

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.mediapipe.tasks.vision)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.media3.ui.compose)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.view)
    implementation(libs.play.services.location)
    implementation(libs.room.runtime)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.junit4)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
