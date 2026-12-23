import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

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
        // Versi naik otomatis tiap build (menit sejak 1970), supaya selalu bisa menimpa APK lama.
        val now = ZonedDateTime.now(ZoneOffset.UTC)
        versionCode = (System.currentTimeMillis() / 60_000L).toInt()
        versionName = "0.24.0-" + now.format(DateTimeFormatter.ofPattern("yyMMdd.HHmm"))

        // Hanya arm64 supaya APK kecil
        ndk {
            abiFilters += "arm64-v8a"
        }

        // Selalu Release untuk kode native, termasuk di APK debug: build debug whisper.cpp
        // puluhan kali lebih lambat dan hasil ukur waktunya tidak berguna.
        externalNativeBuild {
            cmake {
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared")
            }
        }
    }

    // Kunci tanda tangan tetap (di repo) supaya tiap APK baru bisa menimpa yang lama.
    // Ini kunci debug biasa untuk sideload pribadi, bukan kunci rilis.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    // ggml memuat varian CPU dari folder pustaka, jadi .so harus diekstrak saat dipasang.
    packaging {
        jniLibs {
            useLegacyPackaging = true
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

    // Potong video dengan codec hardware bawaan HP (tanpa FFmpeg).
    implementation("androidx.media3:media3-transformer:1.5.1")
    // Pemutar di layar potong.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    // Subtitle ditempel ke video (M6).
    implementation("androidx.media3:media3-effect:1.5.1")

    testImplementation("junit:junit:4.13.2")
}
