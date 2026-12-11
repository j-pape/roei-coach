// :shared = the shared app layer (Compose Multiplatform): screens, theme and texts for Android and iOS.
// Phase 9b-1: walking skeleton. Phase 9b-2: theme, components, Home, Help and Settings live here; the rest of :app moves here in later steps (docs/fase-9b-plan.md).
//
// Android target: the AGP 9 plugin `com.android.kotlin.multiplatform.library`. With AGP 9, `com.android.library` no longer combines with the
// Kotlin Multiplatform plugin (Kotlin is built into AGP); this is the designated form for a KMP library.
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
            version = release(37) { minorApiLevel = 1 } // same as :app (the Compose 1.13 libraries require at least 37.1)
        }
        minSdk = 29
        androidResources { enable = true } // needed for Compose Resources on Android
    }

    // iOS framework for the Xcode app (iosApp/). Dynamic (not static): MediaPipe's Swift package links with `-all_load`, and with a
    // static framework that pulls in every object file, including the duplicate Skiko members in the archive (20,894 "duplicate symbols"). See docs/fase-9b-plan.md.
    // On Linux/Docker, Gradle skips the iOS targets (kotlin.native.ignoreDisabledTargets).
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = false
        }
    }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") } // PlatformContext is an expect class with a typealias on Android

    sourceSets {
        commonMain.dependencies {
            api(project(":core")) // TrailMode and EventDefinition are in the public API of AppSettings
            api(project(":storage")) // session storage (SessionStore): the ViewModels of Sessions, Gallery and Ergometer depend on it (phase 9b-6)
            api(libs.kotlinx.coroutines.core)
            api(libs.androidx.lifecycle.viewmodel) // KMP ViewModel (viewModelScope) for the shared ViewModels
            api(libs.okio)
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            api(compose.components.resources) // api: :app uses StringResource and getString (publicResClass)
            implementation(libs.compose.ui.backhandler)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose) // photo picker (PickVisualMedia) in the shared gallery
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
    publicResClass = true // :app (Android shell) uses Res.string.* for texts outside composables (phase 9b-3)
}
