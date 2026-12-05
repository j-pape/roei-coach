// :core = de analysekern: Kotlin Multiplatform (jvm voor de Android-app, iosArm64/iosSimulatorArm64 voor de iOS-app), geen platformafhankelijkheden
// (port van lab/src/analysis). Productiecode staat volledig in commonMain.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // Gewone JVM-target (geen Android-library-target): :app is een Android-app en haalt de JVM-jar binnen, precies zoals vóór de KMP-omzetting.
    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }
    // iOS-targets: bouwen alleen op macOS; op Linux/Docker slaat Gradle ze over (zie kotlin.native.ignoreDisabledTargets in gradle.properties).
    iosArm64()
    iosSimulatorArm64()
    // Alleen om Kotlin/Native ook zonder Mac te kunnen controleren (compileren + commonTest native draaien in Docker/Linux); niet in de app.
    linuxX64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // De golden-tests lezen JSON/gz uit de testresources en gebruiken JUnit 5 (@TestFactory); die blijven daarom JVM-only.
        // De golden-resources blijven op src/test/resources: de lab-scripts (lab/eval/golden*.mjs) schrijven daarheen en :app leest ze ook.
        jvmTest {
            resources.srcDir("src/test/resources")
        }
        jvmTest.dependencies {
            implementation(project.dependencies.platform(libs.junit.bom))
            implementation(libs.junit.jupiter)
            implementation(libs.kotlinx.serialization.json)
            runtimeOnly(libs.junit.platform.launcher)
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    maxHeapSize = "1g"
}
