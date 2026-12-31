plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.keymic"; compileSdk = 35
    defaultConfig { applicationId = "app.keymic"; minSdk = 33; targetSdk = 35; versionCode = 6; versionName = "2.1"; buildConfigField("String", "MODEL", "\"c2e03f2\""); ndk { abiFilters += "arm64-v8a" } }
    buildFeatures { buildConfig = true }
    androidResources { noCompress += "bin" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    lint { checkReleaseBuilds = false }
}
dependencies { testImplementation("junit:junit:4.13.2"); testImplementation("org.json:json:20240303") }
