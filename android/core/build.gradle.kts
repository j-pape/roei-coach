// :core = de analysekern: Kotlin Multiplatform (jvm voor de Android-app, iosArm64/iosSimulatorArm64 voor de iOS-app), geen platformafhankelijkheden
// (port van lab/src/analysis). Productiecode staat volledig in commonMain.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.zip.GZIPInputStream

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
        // coroutines: alleen voor `suspend` en annulering in de beeldverwerking (analysis/RiderExtractor, FrameSource); het rekenwerk zelf blijft zonder afhankelijkheden
        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            // alleen voor de tests: de golden-bestanden van schijf lezen en parsen (productiecode blijft zonder afhankelijkheden)
            implementation(libs.kotlinx.io.core)
            implementation(libs.kotlinx.serialization.json)
        }
        // JUnit 5 blijft alleen nodig voor de JVM-only tests (PlausibilityTest, LiveWindowBenchTest, PlatformFreeJvmTest).
        jvmTest.dependencies {
            implementation(project.dependencies.platform(libs.junit.bom))
            implementation(libs.junit.jupiter)
            runtimeOnly(libs.junit.platform.launcher)
        }
    }
}

// Golden-data voor alle testplatforms: kopie van src/test/resources (de plek waar de lab-scripts naartoe schrijven en die :app leest) met de
// .gz-bestanden uitgepakt (Kotlin/Native heeft geen gzip in de stdlib). De tests lezen de map via de omgevingsvariabele ROEI_GOLDEN_DIR.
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

// Native testtaken (linuxX64 en iOS-simulator). De simulatortaak start het testproces met `xcrun simctl spawn`, dat alleen variabelen met het
// voorvoegsel SIMCTL_CHILD_ aan het kindproces doorgeeft; daarom zetten we beide namen (de ongebruikte is onschadelijk).
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    dependsOn(prepareGoldenNative)
    environment("ROEI_GOLDEN_DIR", goldenDir)
    environment("SIMCTL_CHILD_ROEI_GOLDEN_DIR", goldenDir)
}
