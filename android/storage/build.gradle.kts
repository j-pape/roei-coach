// :storage = opslag en database (fase 9b-5): Room KMP (sessies en halen), Okio-bestandsopslag (ruw bestand, zijspoor, erg-log) en de kleine JSON-laag daarvoor.
// Geen Compose: alleen :core plus Room/Okio. Targets: android (framework-SQLite, het bestaande gedrag), jvm (voor tests: gebundelde SQLite op Linux),
// iosArm64/iosSimulatorArm64 (gebundelde SQLite), linuxX64 (alleen om Kotlin/Native lokaal te toetsen).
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
            version = release(37) { minorApiLevel = 1 } // gelijk aan :app en :shared
        }
        minSdk = 29
    }
    jvm {
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    iosArm64()
    iosSimulatorArm64()
    // Alleen om Kotlin/Native ook zonder Mac te kunnen controleren (compileren en de tests draaien in Docker/Linux); niet in de app.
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
    // schema's van de Room-database in git, voor migratietests (zie data/AppDatabase.kt); dezelfde map en bestandsnamen als vóór de verhuizing uit :app
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Room-compiler per target (KSP); de iOS-configuraties bestaan alleen als het target op dit platform actief is (op Linux slaat Kotlin ze over)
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
