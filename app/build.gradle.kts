plugins {
  alias(libs.plugins.android.application)
}

android {
  namespace = "dev.homedroid"
  compileSdk = 36

  defaultConfig {
    applicationId = "dev.homedroid"
    minSdk = 26
    targetSdk = 36
    versionCode = 20010
    versionName = "2.0.1"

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
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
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
  testImplementation(libs.junit)
  testImplementation("org.json:json:20240303")
}
