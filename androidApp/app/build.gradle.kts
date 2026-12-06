plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
  id("org.jetbrains.kotlin.plugin.compose")
  id("org.jetbrains.kotlin.plugin.serialization")
}

android {
  namespace = "tech.nishitrk.lights"
  compileSdk = 36
  defaultConfig {
    applicationId = "tech.nishitrk.lights"
    minSdk = 28
    targetSdk = 36
    versionCode = (System.getenv("LIGHTS_BUILD_NUMBER") ?: "1").toInt()
    versionName = "2.0"
    buildConfigField("int", "BUILD_NUMBER", System.getenv("LIGHTS_BUILD_NUMBER") ?: "0")
  }
  signingConfigs {
    // CI drops the release key here (same key every build so updates install over each other).
    create("release") {
      storeFile = file(System.getenv("LIGHTS_KEYSTORE") ?: "debug.keystore")
      storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
    }
  }
  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = if (file(System.getenv("LIGHTS_KEYSTORE") ?: "none").exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
    }
  }
  buildFeatures { compose = true; buildConfig = true }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
  kotlinOptions { jvmTarget = "17" }
  testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
  val bom = platform("androidx.compose:compose-bom:2025.06.01")
  implementation(bom)
  implementation("androidx.core:core-ktx:1.16.0")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
  implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.foundation:foundation")
  implementation("androidx.compose.material3:material3")
  implementation("androidx.compose.material:material-icons-extended:1.7.8")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
  debugImplementation("androidx.compose.ui:ui-tooling")
  testImplementation("junit:junit:4.13.2")
  testImplementation("org.json:json:20240303")
}
