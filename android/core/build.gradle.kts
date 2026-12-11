// :core = the analysis core: Kotlin Multiplatform (jvm for the Android app, iosArm64/iosSimulatorArm64 for the iOS app), no platform dependencies
// (port of lab/src/analysis). Production code lives entirely in commonMain.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.zip.GZIPInputStream

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // Plain JVM target (no Android library target): :app is an Android app and pulls in the JVM jar, exactly as before the KMP conversion.
    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }
    // iOS targets: build only on macOS; on Linux/Docker Gradle skips them (see kotlin.native.ignoreDisabledTargets in gradle.properties).
    iosArm64()
    iosSimulatorArm64()
    // Only to be able to check Kotlin/Native without a Mac too (compile + run commonTest native in Docker/Linux); not in the app.
    linuxX64()

    sourceSets {
        // coroutines: only for `suspend` and cancellation in the image processing (analysis/RiderExtractor, FrameSource); the computation itself stays free of dependencies
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            // only for the tests: reading and parsing the golden files from disk (production code stays free of dependencies)
            implementation(libs.kotlinx.io.core)
            implementation(libs.kotlinx.serialization.json)
        }
        // JUnit 5 remains needed only for the JVM-only tests (PlausibilityTest, LiveWindowBenchTest, PlatformFreeJvmTest).
        jvmTest.dependencies {
            implementation(project.dependencies.platform(libs.junit.bom))
            implementation(libs.junit.jupiter)
            runtimeOnly(libs.junit.platform.launcher)
        }
    }
}

// Golden data for all test platforms: a copy of src/test/resources (the place the lab scripts write to and that :app reads) with the
// .gz files unpacked (Kotlin/Native has no gzip in the stdlib). The tests read the folder via the environment variable ROEI_GOLDEN_DIR.
val prepareGoldenNative = tasks.register("prepareGoldenNative") {
    val src = layout.projectDirectory.dir("src/test/resources")
    val out = layout.buildDirectory.dir("golden-native")
    inputs.dir(src)
    outputs.dir(out)
    doLast {
        val dest = out.get().asFile
        dest.deleteRecursively()
        src.asFile.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(src.asFile).path
            if (rel.endsWith(".gz")) {
                val target = dest.resolve(rel.removeSuffix(".gz")).apply { parentFile.mkdirs() }
                GZIPInputStream(f.inputStream()).use { input -> target.outputStream().use { input.copyTo(it) } }
            } else {
                f.copyTo(dest.resolve(rel).apply { parentFile.mkdirs() })
            }
        }
    }
}
val goldenDir = layout.buildDirectory.dir("golden-native").get().asFile.absolutePath

tasks.named<Test>("jvmTest") {
    dependsOn(prepareGoldenNative)
    environment("ROEI_GOLDEN_DIR", goldenDir)
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    maxHeapSize = "1g"
}

// Native test tasks (linuxX64 and iOS simulator). The simulator task starts the test process with `xcrun simctl spawn`, which passes only variables with the
// prefix SIMCTL_CHILD_ on to the child process; so we set both names (the unused one is harmless).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    dependsOn(prepareGoldenNative)
    environment("ROEI_GOLDEN_DIR", goldenDir)
    environment("SIMCTL_CHILD_ROEI_GOLDEN_DIR", goldenDir)
}
