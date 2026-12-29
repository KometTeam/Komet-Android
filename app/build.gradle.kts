import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

/**
 * A release build signed with a real key when `local.properties` names one — or, on CI, the
 * `KOMET_KEYSTORE`, `KOMET_KEYSTORE_PASSWORD`, `KOMET_KEY_ALIAS` and `KOMET_KEY_PASSWORD`
 * environment variables, so the passwords are never written to a file — and with the debug key
 * otherwise. Without this an unsigned release APK cannot be installed, so the
 * only build ever measured on a device is the debug one — which is far slower than release
 * (no R8, no baseline profile, composables JIT-compiled while they run) and therefore
 * useless for judging performance.
 */
val releaseSigning: Properties? = run {
    val props = Properties()
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { props.load(it) }
    mapOf(
        "komet.keystore" to "KOMET_KEYSTORE",
        "komet.keystore.password" to "KOMET_KEYSTORE_PASSWORD",
        "komet.key.alias" to "KOMET_KEY_ALIAS",
        "komet.key.password" to "KOMET_KEY_PASSWORD",
    ).forEach { (key, variable) -> System.getenv(variable)?.takeIf { it.isNotEmpty() }?.let { props.setProperty(key, it) } }
    props.takeIf { it.getProperty("komet.keystore") != null }
}

android {
    namespace = "pw.komet.app"
    compileSdk = 36

    lint {
        error += "NewApi"
        if (providers.gradleProperty("komet.lintApiOnly").isPresent) {
            checkOnly += "NewApi"
            checkDependencies = false
        }
    }

    defaultConfig {
        applicationId = "pw.komet.app"
        minSdk = 23
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (findProperty("komet.versionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("komet.versionName") as String?) ?: "0.1.0"
        /**
         * Where `latest.json` and the release APKs lie (the original's `--dart-define` update
         * address): `-Pkomet.updateUrl` or `KOMET_UPDATE_URL`. Empty turns updates off.
         */
        val updateUrl = (findProperty("komet.updateUrl") as String?) ?: System.getenv("KOMET_UPDATE_URL").orEmpty()
        buildConfigField("String", "UPDATE_URL", "\"${updateUrl.trim().trimEnd('/')}\"")
    }

    signingConfigs {
        releaseSigning?.let { props ->
            create("release") {
                storeFile = rootProject.file(props.getProperty("komet.keystore"))
                storePassword = props.getProperty("komet.keystore.password")
                keyAlias = props.getProperty("komet.key.alias")
                keyPassword = props.getProperty("komet.key.password")
            }
        }
    }

    /**
     * One APK per ABI: a device installs ~90 KB of native code instead of the ~390 KB that
     * all four architectures take together. A Play bundle does this on its own; this keeps
     * the same saving for APKs installed by hand.
     */
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // The UI ships en and ru only; AndroidX otherwise drags in ~80 locales of strings.
        localeFilters += listOf("en", "ru")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation("kolibri:kolibri-sdk-android:0.1.0")
    implementation(project(":kometcrypto"))
    implementation(project(":opus"))
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-telecom:1.1.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.lifecycle:lifecycle-process:2.9.1")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("com.materialkolor:material-kolor:2.1.1")
    implementation("com.airbnb.android:lottie-compose:6.6.6")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("dev.chrisbanes.haze:haze:1.6.10")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.media3:media3-exoplayer:1.7.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.7.1")
    implementation("androidx.media3:media3-ui:1.7.1")
    implementation("androidx.media3:media3-transformer:1.7.1")
    implementation("androidx.media3:media3-effect:1.7.1")
    implementation("androidx.graphics:graphics-shapes:1.0.1")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-video:1.5.3")
    implementation("androidx.camera:camera-compose:1.5.3")
    implementation("net.zetetic:sqlcipher-android:4.6.1@aar")
    implementation("androidx.sqlite:sqlite:2.5.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260522")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.room:room-testing:2.7.2")
    testImplementation("androidx.work:work-testing:2.10.5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.compose.ui:ui-tooling-preview")
}
