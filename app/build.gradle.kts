import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// One-off pre-filled build for family: preset.properties stays on this PC only (it is in .gitignore).
val presetProps = Properties().apply {
    val f = rootProject.file("preset.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun javaString(v: String?): String =
    "\"" + (v ?: "").replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "uk.terry.terrytv"
    compileSdk = 35

    defaultConfig {
        applicationId = "uk.terry.terrytv"
        minSdk = 28
        targetSdk = 35
        versionCode = 20
        versionName = "0.7.2"
        manifestPlaceholders["appLabel"] = "TerryTV"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "PRESET_SERVER", "\"\"")
        buildConfigField("String", "PRESET_USER", "\"\"")
        buildConfigField("String", "PRESET_PASS", "\"\"")
        buildConfigField("String", "PRESET_DEVICE", "\"\"")
        // Two channels at once (side by side / corner): only in Terry's own build for now.
        buildConfigField("boolean", "DUAL_VIEW", "false")
    }

    // One fixed TerryTV key for every build, so updates install over the top and keep settings (spec R8).
    signingConfigs {
        create("terrytv") {
            storeFile = rootProject.file(keystoreProps.getProperty("storeFile", "terrytv.keystore"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("terrytv")
            buildConfigField("boolean", "DUAL_VIEW", "true")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("terrytv")
        }
        // "family": same app, but the server and login from preset.properties are filled in on first start.
        create("family") {
            initWith(getByName("debug"))
            buildConfigField("boolean", "DUAL_VIEW", "false")
            // Its own app id and name, so it installs alongside the normal TerryTV instead of replacing it.
            applicationIdSuffix = ".family"
            manifestPlaceholders["appLabel"] = presetProps.getProperty("label", "TerryTV Family")
            matchingFallbacks += listOf("debug")
            signingConfig = signingConfigs.getByName("terrytv")
            buildConfigField("String", "PRESET_SERVER", javaString(presetProps.getProperty("server")))
            buildConfigField("String", "PRESET_USER", javaString(presetProps.getProperty("user")))
            buildConfigField("String", "PRESET_PASS", javaString(presetProps.getProperty("pass")))
            buildConfigField("String", "PRESET_DEVICE", javaString(presetProps.getProperty("device")))
        }
        // "familyPublish": the family app with no login inside, for the Drive update folder (v0.5).
        // Installs over a family copy and keeps the login already saved on that TV.
        create("familyPublish") {
            initWith(getByName("debug"))
            buildConfigField("boolean", "DUAL_VIEW", "false")
            matchingFallbacks += listOf("debug")
            signingConfig = signingConfigs.getByName("terrytv")
            applicationIdSuffix = ".family"
            manifestPlaceholders["appLabel"] = presetProps.getProperty("label", "TerryTV Family")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.tv:tv-material:1.0.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.0") // recordings still in progress (v0.7)
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1") // MP2 sound (v0.7.2); keep in step with media3

    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.0")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
