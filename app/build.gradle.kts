plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cinematv.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cinematv.app"
        minSdk = 23
        targetSdk = 34
        // GitHub builds pass -PbuildNumber=<run number>; every build gets a higher version (needed for updates).
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull()
        versionCode = build?.plus(100) ?: 3
        versionName = "1.36" + (build?.let { ".$it" } ?: "")
        // The text reader's parts (Settings → Pictures → Check titles on pictures) for the chips TVs use:
        // without this, its parts for PC chips would ship too, for nothing.
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        // TMDB key from the GitHub secret TMDB_API_KEY (never written in the code); empty = TMDB pictures off.
        val tmdbKey = (System.getenv("TMDB_API_KEY") ?: "").trim().replace("\"", "")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
    }

    // One permanent key for every build, so new versions install over old ones (and the in-app updater works).
    signingConfigs {
        create("cinematv") {
            storeFile = file("cinematv.keystore")
            storePassword = "cinematv-key"
            keyAlias = "cinematv"
            keyPassword = "cinematv-key"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("cinematv")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Installs the libraries' precompiled screen profiles on sideloaded installs: faster first launch, less stutter.
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.5")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    // the videos kept on the TV (the cache's index)
    implementation("androidx.media3:media3-database:1.4.1")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // the text reader: reads the titles written on the cards' pictures, on the TV itself (bundled, no Play services needed)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
