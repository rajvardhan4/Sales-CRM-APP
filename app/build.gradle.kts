import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The signing key lives outside this (public) repository. Without it the release build is simply not signed.
val keys = Properties().apply {
    val path = System.getenv("SALES_DIALER_KEYS") ?: "C:/Android/keys/keystore.properties"
    file(path).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

val app = Properties().apply { file("C:/Android/keys/app.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.salespipeline.dialer"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.salespipeline.dialer"
        minSdk = 29
        targetSdk = 36
        versionCode = 11
        versionName = "2.7"
        // Not a secret, but not for the public repository either: crmUrl=https://... in C:/Android/keys/app.properties.
        buildConfigField("String", "CRM_URL", "\"${app.getProperty("crmUrl", "")}\"")
        buildConfigField("boolean", "LOCAL_HTTP", "false")
        // New versions are published as GitHub releases of this repository (see release.sh); the app asks here.
        buildConfigField("String", "UPDATE_URL", "\"https://api.github.com/repos/rajvardhan4/Sales-CRM-APP/releases/latest\"")
    }
    signingConfigs {
        if (keys.isNotEmpty()) create("release") {
            storeFile = file(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            // Smaller and faster. proguard-rules.pro keeps the recorder, which is started by class name from the phone's shell.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            signingConfig = signingConfigs.findByName("release")
        }
        // Same as release, but may talk to a CRM on this PC from the emulator (http://10.0.2.2). Never hand this one out.
        create("local") {
            initWith(getByName("release"))
            applicationIdSuffix = ".local"
            ndk { abiFilters += "x86_64" }
            buildConfigField("boolean", "LOCAL_HTTP", "true")
            buildConfigField("String", "CRM_URL", "\"http://10.0.2.2:3100\"")
            buildConfigField("String", "UPDATE_URL", "\"http://10.0.2.2:3100/test/release\"")
            matchingFallbacks += "release"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { localeFilters += "en" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources { excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/**", "org/bouncycastle/**") } }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
