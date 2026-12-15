plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.gashtiar.ahmadburhan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gashtiar.ahmadburhan"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        buildConfigField("String", "TOPIC", "\"ahmadburhan-63caf5e3f4fcc64823049cfa\"")
        buildConfigField("String", "PUBKEY", "\"MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE5rk+T5ccTEHCNoBlWLS7BZmK2EDTuAhoxP62yxvOqVlAOEhSyk114UtPg0tQZqnB+pYjEeRO/Dy4UH74jvMLNA==\"")
    }
    buildFeatures { compose = true; buildConfig = true }

    signingConfigs {
        create("release") {
            storeFile = file("ahmadburhan.jks")
            storePassword = "ahmadburhan123"
            keyAlias = "ahmadburhan"
            keyPassword = "ahmadburhan123"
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
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
}
