import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.cuepoint"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cuepoint"
        // Wear OS 3.0+ (API 30+)
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"${localProps["spotify.clientId"] ?: ""}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // android.util.Log and SystemClock are stubs on the JVM: return defaults instead of throwing.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Wear OS + Compose foundation
    implementation("androidx.wear.compose:compose-material:1.6.1")
    implementation("androidx.wear.compose:compose-foundation:1.6.1")
    implementation("androidx.activity:activity-compose:1.10.0")

    // Icons
    implementation("androidx.compose.material:material-icons-extended:1.6.1")

    // HTTP client – lightweight and modern (alternative to Retrofit)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coroutines – for async HTTP calls (≈ async/await in C#)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // DataStore – token storage (≈ SecureStorage)
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // ViewModel + StateFlow (≈ INotifyPropertyChanged + ObservableProperty<T>)
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")   // LifecycleEventEffect

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")   // the coroutines version the build resolves to
    testImplementation("org.json:json:20240303")   // android.jar only has a stub of org.json
}
