plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.example.wavewall"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.example.wavewall"
        minSdk = 26
        targetSdk = 36
        val vc = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
        val vn = (project.findProperty("versionName") as String?)?.takeIf { it.isNotBlank() } ?: "1.0"
        versionCode = vc
        versionName = vn

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val ksPath = System.getenv("SIGNING_KEYSTORE_PATH")
    val ksPassword = System.getenv("SIGNING_KEYSTORE_PASSWORD")
    val keyAliasName = System.getenv("SIGNING_KEY_ALIAS")
    val keyPasswordValue = System.getenv("SIGNING_KEY_PASSWORD")
    val hasPersistentSigning = !ksPath.isNullOrBlank() &&
        !ksPassword.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() &&
        !keyPasswordValue.isNullOrBlank()

    signingConfigs {
        if (hasPersistentSigning) {
            create("persistent") {
                storeFile = file(ksPath!!)
                storePassword = ksPassword
                keyAlias = keyAliasName
                keyPassword = keyPasswordValue
            }
        }
    }

    buildTypes {
        debug {
            if (hasPersistentSigning) {
                signingConfig = signingConfigs.getByName("persistent")
            }
        }
        release {
            isMinifyEnabled = false
            if (hasPersistentSigning) {
                signingConfig = signingConfigs.getByName("persistent")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}