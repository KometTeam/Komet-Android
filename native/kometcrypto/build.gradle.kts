plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

val kometCryptoDir = rootProject.file(providers.gradleProperty("komet.crypto.dir").get())

android {
    namespace = "pw.kometcrypto"
    compileSdk = 36
    ndkVersion = "27.0.12077973"

    defaultConfig {
        minSdk = 23
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += "-DKOMET_CRYPTO_DIR=${kometCryptoDir.absolutePath}"
                arguments += "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
                providers.environmentVariable("KOMET_CCACHE").orNull?.let { ccache ->
                    arguments += "-DCMAKE_C_COMPILER_LAUNCHER=$ccache"
                    arguments += "-DCMAKE_CXX_COMPILER_LAUNCHER=$ccache"
                }
                arguments += "-DKC_BUILD_SHARED=OFF"
            }
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
}
