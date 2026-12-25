plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.akmovieverse.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.akmovieverse.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.3"

        buildConfigField(
            "String",
            "REMOTE_DOMAINS_URL",
            "\"https://raw.githubusercontent.com/aq852/aonestream/main/domains.json\""
        )
        buildConfigField(
            "String",
            "PRIMARY_MIRROR",
            "\"https://akmovieverse.vercel.app\""
        )
        buildConfigField(
            "String",
            "BACKUP_MIRROR",
            "\"https://aonestream.netlify.app\""
        )
        buildConfigField(
            "String",
            "GITHUB_RELEASES_API",
            "\"https://api.github.com/repos/aq852/akmovieverse-app/releases/latest\""
        )
        buildConfigField(
            "String",
            "TELEGRAM_CHANNEL_URL",
            "\"https://t.me/AkMovieVerse\""
        )
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.androidx.webkit)
}
