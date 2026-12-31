plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Backend URL: single source of truth = `vpnApiBaseUrl` in android/gradle.properties.
// Moving the backend (e.g. to another host) means changing only that one line.
val apiBase: String = (project.findProperty("vpnApiBaseUrl") as String?)?.trim()?.trimEnd('/')
    .takeIf { !it.isNullOrBlank() }
    ?: throw GradleException("vpnApiBaseUrl is missing in android/gradle.properties")
require(apiBase.startsWith("https://")) { "vpnApiBaseUrl must be HTTPS: $apiBase" }

android {
    namespace = "com.milad.vpn"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.milad.vpn"
        minSdk = 26
        targetSdk = 34
        versionCode = 107
                        versionName = "4.3.11"
        buildConfigField("String", "API_BASE_URL", "\"${apiBase.trimEnd('/')}\"")
    }

    // Two APKs, one app: identical code, applicationId, versionName,
    // versionCode and signing. Only the bundled native ABIs differ, so a
    // user can install either file over the other and future updates only
    // need the shared versionCode in defaultConfig to increase.
    flavorDimensions += "distribution"
    productFlavors {
        create("universal") {
            dimension = "distribution"
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
        create("lite") {
            dimension = "distribution"
            ndk { abiFilters += listOf("arm64-v8a") }
        }
    }

    signingConfigs {
        create("release") {
            // مقادیر را در ~/.gradle/gradle.properties یا متغیر محیطی بگذارید، نه در مخزن
            val ks = System.getenv("VPN_KEYSTORE") ?: (project.findProperty("VPN_KEYSTORE") as String?)
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("VPN_KEYSTORE_PASSWORD") ?: project.findProperty("VPN_KEYSTORE_PASSWORD") as String?
                keyAlias = System.getenv("VPN_KEY_ALIAS") ?: project.findProperty("VPN_KEY_ALIAS") as String?
                keyPassword = System.getenv("VPN_KEY_PASSWORD") ?: project.findProperty("VPN_KEY_PASSWORD") as String?
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingConfigs.getByName("release").storeFile != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    // هسته Xray: فایل libv2ray.aar از پروژه AndroidLibXrayLite را در app/libs قرار دهید (راهنما: app/libs/README.md)
    // Explicit single file, never a wildcard: a stray .aar/.jar dropped into
    // libs/ must not silently enter the APK. CI pins its SHA-256.
    implementation(files("libs/libv2ray.aar"))

    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
