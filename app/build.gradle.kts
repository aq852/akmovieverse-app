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
        versionCode = 13
        versionName = "1.1.2"

        buildConfigField(
            "String",
            "REMOTE_DOMAINS_URL",
            "\"https://raw.githubusercontent.com/aq852/akmovieverse-app/main/domains.json\""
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
        buildConfigField(
            "String",
            "ANNOUNCEMENTS_URL",
            "\"https://raw.githubusercontent.com/aq852/akmovieverse-app/main/announcements.json\""
        )
    }

    base {
        archivesName.set("AkMovieVerse-v${defaultConfig.versionName}")
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("RELEASE_KEYSTORE_PATH")
                ?: rootProject.file("keystore/akmovieverse-release.jks").takeIf { it.exists() }?.absolutePath
            if (ksPath != null) {
                storeFile = file(ksPath)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD") ?: "AkMovieVerse@2026"
                keyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: "akmovieverse"
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: "AkMovieVerse@2026"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseSigning = signingConfigs.findByName("release")
            signingConfig = if (releaseSigning?.storeFile != null) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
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
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.biometric)
}
