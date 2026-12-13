import com.android.build.api.variant.BuildConfigField
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.baselineprofile)
}

// SERVER_URL / WEB_CLIENT_ID: -P flag or android/local.properties; never in Kotlin source.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun config(name: String, default: String): String =
    (findProperty(name) as String?) ?: localProps.getProperty(name) ?: default

android {
    namespace = "com.shaurya.shopfront"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.shaurya.shopfront"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = "0.1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "SERVER_URL", "\"${config("SERVER_URL", "https://poojabookdipo.armymedicinesupplier.in")}\"")
        buildConfigField("String", "WEB_CLIENT_ID", "\"${config("WEB_CLIENT_ID", "")}\"")
        // false only in the `benchmark` build type: pull, prefetch, tap upload and the outbox never run (T16, P29).
        buildConfigField("boolean", "BACKGROUND_SYNC", "true")
    }

    // Release key: ~/.shopfront-keys/key.properties (outside the repo). Absent (CI) -> unsigned release.
    val keyProps = Properties()
    val keyFile = file((findProperty("shopfront.keyProperties") as String?) ?: "${System.getProperty("user.home")}/.shopfront-keys/key.properties")
    val hasKey = keyFile.exists()
    if (hasKey) {
        keyFile.inputStream().use { keyProps.load(it) }
        signingConfigs.create("release") {
            storeFile = file(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    } else {
        logger.lifecycle("shopfront: no key.properties at ${keyFile.path}; release build will be UNSIGNED")
    }

    buildTypes {
        release {
            if (hasKey) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Macrobenchmark target: release-like, signed with the DEBUG key (never the release keystore), profileable (src/benchmark manifest).
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            isDebuggable = false
            buildConfigField("boolean", "BACKGROUND_SYNC", "false")
        }
    }
    // The baselineprofile plugin makes its own build types (nonMinifiedRelease, benchmarkRelease) to run the generator
    // against. Give them what `benchmark` has: the seed source set and no background sync.
    val generatorTypes = setOf("nonMinifiedRelease", "benchmarkRelease")
    sourceSets.configureEach {
        if (name in generatorTypes) {
            kotlin.srcDir("src/benchmark/kotlin")
            assets.srcDir("src/benchmark/assets")
            manifest.srcFile("src/benchmark/AndroidManifest.xml")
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
}

// Variant API, not the build type DSL: the plugin's types copy `release` after our configureEach and lose a DSL override.
androidComponents {
    onVariants { v ->
        if (v.buildType in setOf("nonMinifiedRelease", "benchmarkRelease"))
            v.buildConfigFields?.put("BACKGROUND_SYNC", BuildConfigField("boolean", "false", "profile generator: no background sync"))
        // Every seed-carrying variant: its own app id (installs beside the live app, never over it) and the DEBUG key,
        // never the release key. The plugin's types copy `release`, so this is set here, on the variant.
        if (v.buildType in setOf("benchmark", "nonMinifiedRelease", "benchmarkRelease")) {
            v.applicationId.set("com.shaurya.shopfront.benchmark") // = defaultConfig applicationId + ".benchmark"
            v.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
        }
    }
}

// Generated profile goes to src/main (app/src/main/generated/baselineProfiles/), so it is packaged into the
// `benchmark` APK the macrobenchmarks measure, and into release.
baselineProfile {
    mergeIntoMain = true
}

kotlin {
    jvmToolchain(17)
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.room.runtime)
    
    implementation(libs.room.paging)
    implementation(libs.androidx.paging.common)
    ksp(libs.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.mlkit.subject.segmentation)
    implementation(libs.mlkit.barcode)
    implementation(libs.zxing.core)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
