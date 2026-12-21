plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "dev.cukurmantep"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.cukurmantep"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        // Hanya arm64 supaya APK kecil
        ndk {
            abiFilters += "arm64-v8a"
        }

        // Selalu Release untuk kode native, termasuk di APK debug: build debug whisper.cpp
        // puluhan kali lebih lambat dan hasil ukur waktunya tidak berguna.
        externalNativeBuild {
            cmake {
                arguments += "-DCMAKE_BUILD_TYPE=Release"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // Skema Plan dibaca dari satu sumber (schema/plan.schema.json), tanpa salinan di kode.
    sourceSets {
        getByName("main") {
            assets.srcDir("../schema")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation("junit:junit:4.13.2")
}
