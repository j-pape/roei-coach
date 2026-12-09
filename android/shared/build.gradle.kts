// :shared = de gedeelde app-laag (Compose Multiplatform): schermen, thema en teksten voor Android en iOS.
// Fase 9b-1: walking skeleton. Fase 9b-2: thema, componenten, Home, Help en Instellingen wonen hier; de rest van :app verhuist hierheen in latere stappen (docs/fase-9b-plan.md).
//
// Android-target: de AGP 9-plug-in `com.android.kotlin.multiplatform.library`. Met AGP 9 combineert `com.android.library` niet meer met de
// Kotlin Multiplatform-plug-in (Kotlin zit ingebouwd in AGP); dit is de aangewezen vorm voor een KMP-bibliotheek.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    androidLibrary {
        namespace = "nl.roeicoach.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 1 } // gelijk aan :app (de Compose 1.13-bibliotheken eisen minimaal 37.1)
        }
        minSdk = 29
        androidResources { enable = true } // nodig voor Compose Resources op Android
    }

    // iOS-framework voor de Xcode-app (iosApp/). Dynamisch (niet statisch): MediaPipe's Swift-package linkt met `-all_load`, en dat trekt bij een
    // statisch framework elk object-bestand binnen, ook de dubbele Skiko-leden in het archief (20.894 "duplicate symbols"). Zie docs/fase-9b-plan.md.
    // Op Linux/Docker slaat Gradle de iOS-targets over (kotlin.native.ignoreDisabledTargets).
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = false
        }
    }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") } // PlatformContext is een expect-klasse met een typealias op Android

    sourceSets {
        commonMain.dependencies {
            api(project(":core")) // TrailMode en EventDefinition staan in de publieke API van AppSettings
            api(project(":storage")) // sessie-opslag (SessionStore): de ViewModels van Sessies, Galerij en Ergometer hangen ervan af (fase 9b-6)
            api(libs.kotlinx.coroutines.core)
            api(libs.androidx.lifecycle.viewmodel) // KMP-ViewModel (viewModelScope) voor de gedeelde ViewModels
            api(libs.okio)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            api(compose.components.resources) // api: :app gebruikt StringResource en getString (publicResClass)
            implementation(libs.compose.ui.backhandler)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose) // fotokiezer (PickVisualMedia) in de gedeelde galerij
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.resources {
    packageOfResClass = "nl.roeicoach.shared.resources"
    generateResClass = always
    publicResClass = true // :app (Android-schil) gebruikt Res.string.* voor teksten buiten composables (fase 9b-3)
}
