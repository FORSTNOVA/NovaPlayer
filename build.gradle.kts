buildscript {
    dependencies {
        // AGP 9 内置 Kotlin 默认附带 KGP 2.2.10，这里升级到与 Compose 编译器匹配的版本
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.20")
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}
