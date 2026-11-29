plugins {
    kotlin("jvm") version "2.2.20" apply false
    id("com.android.application") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20" apply false
}

allprojects {
    group = "com.ide"
    version = "0.1.0"
}
