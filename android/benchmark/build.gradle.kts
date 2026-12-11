plugins {
    alias(libs.plugins.android.test)
}

android {
    namespace = "com.shaurya.shopfront.benchmark"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        minSdk = 29
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    targetProjectPath = ":app"
    // Macrobenchmark runs in its own process and drives the target app.
    experimentalProperties["android.experimental.self-instrumenting"] = true
    buildTypes {
        // Same name as :app's benchmark build type, so ./gradlew :benchmark:connectedBenchmarkAndroidTest targets it.
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}
