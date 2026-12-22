plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.c_c_market"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ccm.market"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    // Google barkod okuyucu
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}