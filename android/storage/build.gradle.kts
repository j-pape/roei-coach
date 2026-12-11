// :storage = storage and database (phase 9b-5): Room KMP (sessions and strokes), Okio file storage (raw file, sidecar, erg log) and the small JSON layer for that.
// No Compose: only :core plus Room/Okio. Targets: android (framework SQLite, the existing behaviour), jvm (for tests: bundled SQLite on Linux),
// iosArm64/iosSimulatorArm64 (bundled SQLite), linuxX64 (only to check Kotlin/Native locally).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.ksp)
}

kotlin {
    androidLibrary {
        namespace = "nl.roeicoach.storage"
        compileSdk {
            version = release(37) { minorApiLevel = 1 } // same as :app and :shared
        }
        minSdk = 29
    }
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    iosArm64()
    iosSimulatorArm64()
    // Only to be able to check Kotlin/Native without a Mac too (compiling and running the tests happen in Docker/Linux); not in the app.
    linuxX64()

    compilerOptions {
        freeCompilerArgs.addAll("-Xexpect-actual-classes", "-opt-in=kotlin.uuid.ExperimentalUuidApi", "-opt-in=kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.room.runtime)
            api(libs.okio)
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.okio.fakefilesystem)
            implementation(libs.kotlinx.coroutines.test)
        }
        nativeMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        jvmMain.dependencies {
            implementation(libs.sqlite.bundled)
        }
        jvmTest.dependencies {
            implementation(libs.room.testing)
        }
    }
}

ksp {
    // schemas of the Room database in git, for migration tests (see data/AppDatabase.kt); same directory and file names as before the move out of :app
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Room compiler per target (KSP); the iOS configurations only exist if the target is active on this platform (on Linux Kotlin skips them)
    add("kspAndroid", libs.room.compiler)
    add("kspJvm", libs.room.compiler)
    listOf("kspIosArm64", "kspIosSimulatorArm64", "kspLinuxX64").forEach { name ->
        if (configurations.findByName(name) != null) add(name, libs.room.compiler)
    }
}

tasks.withType<Test>().configureEach {
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
