import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cinematv.app"
    // Built against Android 16 (API 36): Media3 1.10 needs it. The app still behaves as before (targetSdk below).
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cinematv.app"
        minSdk = 23
        targetSdk = 34
        // GitHub builds pass -PbuildNumber=<run number>; every build gets a higher version (needed for updates).
        // A build of any branch but main (-PbuildChannel=dev) is a development build, never mistaken for a release:
        // "1.64-dev.184", named "Cinemana TV dev" on the TV. versionName's number is the release being worked on.
        val build = (project.findProperty("buildNumber") as String?)?.toIntOrNull()
        val dev = project.findProperty("buildChannel") == "dev"
        versionCode = build?.plus(100) ?: 3
        versionName = "1.65" + (if (dev) "-dev" else "") + (build?.let { ".$it" } ?: "")
        // (the screens' pictures say "1.x": the same picture whatever the version, so raising it changes no screen)
        if (project.hasProperty("screens")) versionName = "1.x"
        buildConfigField("boolean", "DEV_BUILD", dev.toString())
        resValue("string", "app_name", if (dev) "Cinemana TV dev" else "Cinemana TV")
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
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
    // The fonts stay uncompressed in the APK: Android maps them straight from it (one copy, read as needed) instead of
    // unpacking each into memory (Google Sans alone is 5 MB, set four ways)
    androidResources { noCompress += "ttf" }
    // The tests (app/src/test) run on the computer that builds the app, where Android's own parts are stand-ins:
    // they answer 0 / false / nothing instead of stopping the test.
    testOptions {
        unitTests.isReturnDefaultValues = true
        // the screens (app/src/testDebug: Robolectric) read the app's own resources and manifest
        unitTests.isIncludeAndroidResources = true
    }
}

// (Kotlin 2.2+ no longer takes the old kotlinOptions { } block: the same setting, written the new way)
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// A test that fails shows in the build's log what it expected and what it got, not only its name.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    testLogging {
        events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    // The screens: pictures of the real composables with made-up titles (app/src/testDebug/.../screens), drawn by
    // Robolectric's native graphics only when asked (-Pscreens: the Screens workflow). Every other build skips them.
    val screens = project.hasProperty("screens")
    systemProperty("roborazzi.test.record", screens.toString())
    if (screens) maxHeapSize = "3g" else exclude("**/screens/**")
}

dependencies {
    // Compose 1.10.6 (the last 1.10, 25 Mar 2026), Material3 1.4.0: smoother lists and lighter modifiers
    // (2026.03.01 is the BOM with 1.10.6; there is no 2026.04.00, and 2026.04.01 is already Compose 1.11)
    val composeBom = platform("androidx.compose:compose-bom:2026.03.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    // Installs the libraries' precompiled screen profiles on sideloaded installs: faster first launch, less stutter.
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    // (kept as it is: the Back key works the same)
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    // 2.9 (2.10 would need AGP 9): pages change the same way, so the move from Home works as it did
    implementation("androidx.navigation:navigation-compose:2.9.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    val media3 = "1.10.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    // the videos kept on the TV (the cache's index)
    implementation("androidx.media3:media3-database:$media3")

    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // the text reader: reads the titles written on the cards' pictures, on the TV itself (bundled, no Play services needed)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // The tests every GitHub build runs before making the app (app/src/test): a broken update stops there.
    testImplementation("junit:junit:4.13.2")
    // Android's own org.json, for the tests: the pictures' lookups read TMDB's answers with it (the stand-in reads nothing)
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")

    // The screens (app/src/testDebug): Robolectric draws the real composables, Roborazzi saves the pictures. Test-only:
    // none of it is in the app (ui-test-manifest only adds the test's empty activity to debug builds, never released).
    testDebugImplementation(composeBom)
    testDebugImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testDebugImplementation("org.robolectric:robolectric:4.18.1")
    testDebugImplementation("io.github.takahirom.roborazzi:roborazzi:1.82.0")
    testDebugImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.82.0")
    testDebugImplementation("androidx.test.ext:junit:1.2.1")
}
