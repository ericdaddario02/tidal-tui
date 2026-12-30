plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.tidal"
    compileSdk = 36
    defaultConfig { applicationId = "dev.tidal"; minSdk = 26; targetSdk = 36; versionCode = 1; versionName = "0.1" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    lint {
        checkReleaseBuilds = false
    }
}
dependencies {
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("net.java.dev.jna:jna:5.15.0@aar")
}
