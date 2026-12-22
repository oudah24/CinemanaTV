plugins {
    // AGP 8.13: builds against Android 16 (API 36), which Media3 1.10 needs; officially paired with Kotlin 2.3.
    id("com.android.application") version "8.13.2" apply false
    // Kotlin 2.3: its Compose compiler makes the app's own screens pausable (Compose 1.10's smoother lists).
    id("org.jetbrains.kotlin.android") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
}
