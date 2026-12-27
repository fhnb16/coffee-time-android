plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
}

android {
    namespace = "ru.fhnb.coffeetime"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        applicationId = "ru.fhnb.coffeetime"
        minSdk = 26
        targetSdk = 37
        versionCode = providers.environmentVariable("COFFEE_VERSION").orElse("1").get().toInt()
        versionName = "1.0.$versionCode"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
    }
}

dependencies {
    implementation(platform(libs.bom))
    implementation(libs.activity)
    implementation(libs.material)
    implementation(libs.foundation)
    implementation(libs.lifecycle)
    implementation(libs.viewmodel)
    implementation(libs.core)
    implementation(libs.datastore)
    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(platform(libs.bom))
    androidTestImplementation(libs.runner)
    androidTestImplementation(libs.androidjunit)
    androidTestImplementation(libs.uitest)
    debugImplementation(libs.testmanifest)
}
