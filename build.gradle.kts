// Root build script: declares plugin versions once so the modules apply them without versions.
buildscript {
    dependencies {
        // AGP 9 ships built-in Kotlin (KGP 2.2.10 by default). Pin it up to the version
        // the Compose compiler plugin below uses, so the app's Kotlin compiler and the
        // Compose plugin agree. Without this the app fails with a compiler-version mismatch.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.3.21")
    }
}

plugins {
    id("com.android.application") version "9.2.0" apply false
    id("org.jetbrains.kotlin.jvm") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21" apply false
}
