plugins {
    // AGP 9 compiles Kotlin itself, so there is no separate Kotlin Android plugin.
    id("com.android.application") version "9.0.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
}
