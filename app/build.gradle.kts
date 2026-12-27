plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

val releaseKeystore: String? = System.getenv("KEYSTORE_FILE")

android {
    namespace = "io.github.novicek000.recoveryswaper"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.novicek000.recoveryswaper"
        minSdk = 26
        targetSdk = 37
        versionCode = 3
        versionName = "1.0.2"
        buildConfigField("String", "RELEASES_API", "\"https://api.github.com/repos/Novicek000/RecoverySwaper/releases?per_page=20\"")
        buildConfigField("String", "DOWNLOADS", "\"https://github.com/Novicek000/RecoverySwaper/releases/download/\"")
        manifestPlaceholders["cleartext"] = false
    }

    androidResources {
        localeFilters += listOf("en", "pl")
        generateLocaleConfig = true
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "recoveryswaper"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
        // The release build for scripts/device-test.sh, which serves updates from the computer.
        create("deviceTest") {
            initWith(getByName("release"))
            buildConfigField("String", "RELEASES_API", "\"http://127.0.0.1:8099/releases.json\"")
            buildConfigField("String", "DOWNLOADS", "\"http://127.0.0.1:8099/\"")
            manifestPlaceholders["cleartext"] = true
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxParallelForks = 3
            it.systemProperty("robolectric.dependency.repo.id", "central-mirror")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
        }
    }
}

// Stands in for a future release: -PtestVersion=99
androidComponents {
    onVariants(selector().withBuildType("deviceTest")) { variant ->
        val version = providers.gradleProperty("testVersion").orNull ?: return@onVariants
        variant.outputs.forEach {
            it.versionCode.set(version.toInt())
            it.versionName.set("$version.0")
        }
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.activity.compose)
    implementation(libs.appcompat)
    implementation(libs.biometric)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
