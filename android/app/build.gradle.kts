plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val apiBase = rootProject.file("api_base.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }
    ?: "https://croxtv-api.example.workers.dev"

val siteUrl = rootProject.file("site_url.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() } ?: ""

android {
    namespace = "com.engplayer.app"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.crox.tv"
        minSdk = 21
        targetSdk = 34
        versionCode = 103
        versionName = "2.01"
        buildConfigField("String", "API_BASE", "\"$apiBase\"")
        buildConfigField("String", "BRANDING_URL", "\"$apiBase/api/branding\"")
        buildConfigField("String", "SITE_URL", "\"$siteUrl\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("KEYSTORE") ?: "../engplayer.keystore")
            storePassword = System.getenv("KS_PASS") ?: "engplayer2026"
            keyAlias = System.getenv("KEY_ALIAS") ?: "engplayer"
            keyPassword = System.getenv("KS_PASS") ?: "engplayer2026"
        }
    }

    // TV (kumandalı) ve telefon (dokunmatik) için ayrı APK
    flavorDimensions += "form"
    productFlavors {
        create("tv") {
            dimension = "form"
            buildConfigField("boolean", "PHONE", "false")
            buildConfigField("String", "APK_ASSET", "\"CROXTV.apk\"")
        }
        create("phone") {
            dimension = "form"
            applicationId = "com.crox.tv.phone"
            resValue("string", "app_name", "CROX Mobil TV")
            buildConfigField("boolean", "PHONE", "true")
            buildConfigField("String", "APK_ASSET", "\"CROXTV-Phone.apk\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
