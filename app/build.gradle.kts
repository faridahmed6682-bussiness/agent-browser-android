plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val ciVersionCode = System.getenv("ANDROID_VERSION_CODE")?.trim()?.toIntOrNull() ?: 1
val ciVersionName = System.getenv("ANDROID_VERSION_NAME")?.trim()?.takeIf { it.isNotEmpty() } ?: "1.0.0"
android {
    namespace = "com.farid.agentbrowser"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.farid.agentbrowser"
        minSdk = 26 // Android 8+ (M10 Android 10 সহ); FGS/notification API নিরাপদ
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = ciVersionName
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
}
