plugins {
    id("com.android.application")
}

android {
    namespace = "id.fredyns.calendar_watch"
    compileSdk = 36

    defaultConfig {
        applicationId = "id.fredyns.calendar_watch"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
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
    testImplementation("junit:junit:4.13.2")
}
