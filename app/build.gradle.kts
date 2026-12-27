plugins {
  alias(libs.plugins.android.application)
}

val hasGoogleServices = file("google-services.json").exists()
if (hasGoogleServices) {
  apply(plugin = libs.plugins.google.services.get().pluginId)
}

android {
  namespace = "dev.homedroid"
  compileSdk = 36

  buildFeatures {
    buildConfig = true
  }

  defaultConfig {
    applicationId = "dev.pidroid"
    minSdk = 26
    targetSdk = 36
    versionCode = 20022
    versionName = "2.2.0"

    val buildTimeMs = (project.findProperty("pidroid.buildTimeMs") as String?)?.toLongOrNull()
      ?: System.currentTimeMillis()
    buildConfigField("long", "BUILD_TIME_MS", "${buildTimeMs}L")

    ndk {
      // All bundled daemon binaries (proot, sshd, cloudflared, tailscaled, ffmpeg, caddy)
      // ship only for 64-bit ABIs; exclude incomplete 32-bit libs pulled by transitive deps.
      abiFilters += listOf("arm64-v8a", "x86_64")
    }

    testInstrumentationRunner = "dev.homedroid.CameraHardwareTest"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      buildConfigField("String", "BUILD_CHANNEL", "\"stable\"")
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      buildConfigField("String", "BUILD_CHANNEL", "\"debug\"")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }

  packaging {
    jniLibs {
      // The daemons are executables disguised as lib*.so. They must be extracted to
      // nativeLibraryDir (the only exec-allowed location for targetSdk >= 29) and left unstripped.
      useLegacyPackaging = true
      keepDebugSymbols += "**/*.so"
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

dependencies {
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.ai)
  implementation(libs.firebase.appcheck.recaptcha)
  implementation(libs.firebase.appcheck.debug)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.androidx.lifecycle.runtime.ktx)

  testImplementation(libs.junit)
  testImplementation("org.json:json:20240303")
}
