buildscript {
    repositories {
        google()
    }
    dependencies {
        // LiteRT-LM ships Java 25 class files; the R8 bundled with AGP 8.7 can't read them.
        classpath("com.android.tools:r8:9.6.1")
    }
}

plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}
