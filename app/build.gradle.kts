plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.hyperisland"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.hypertune.app"
        minSdk = 33
        targetSdk = 36
        versionCode = 28
        versionName = "3.2.0"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        // AGP 的 Compose Preview 任务需要已编译的 Android 资源。
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildTypes {
        release {
            // 测试包：直接复用 debug 签名，保证可直接安装。
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21
    }
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.jetbrains.compose.foundation)
    implementation(libs.bundles.miuix)
    implementation(libs.androidx.graphics.shapes)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
}
