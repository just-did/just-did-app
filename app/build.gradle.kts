import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

// 读取签名配置（keystore.properties 已被 gitignore 排除）
val keystorePropertiesFile = file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

val baseVersionCode = 13

android {
    namespace = "com.zhouyp.justdid"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.zhouyp.justdid"
        minSdk = 26
        targetSdk = 36
        versionCode = baseVersionCode
        versionName = "1.3.5"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }

    buildTypes {
        debug {
            // Explicit isolated visual-regression package; never touches the installed .debug app.
            val visualFixture = providers.gradleProperty("jdThemeVisualFixture").orNull
            require(visualFixture == null || visualFixture == "true" || visualFixture == "false") {
                "jdThemeVisualFixture must be true or false"
            }
            applicationIdSuffix = if (visualFixture == "true") ".visual" else ".debug"
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 无 keystore.properties 时输出未签名 APK，避免开源用户构建失败
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

// Only the locally installed debug upgrade fixture may override the version code.
// No property means the unchanged app version; release variants never read this override.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val raw = providers.gradleProperty("jdThemeUpgradeFixture").orNull
        if (raw != null) {
            require(raw.matches(Regex("[1-9][0-9]*"))) {
                "jdThemeUpgradeFixture must be a positive decimal integer"
            }
            val fixtureCode = requireNotNull(raw.toIntOrNull()) {
                "jdThemeUpgradeFixture is outside Int range"
            }
            require(fixtureCode in (baseVersionCode + 1)..2_100_000_000) {
                "jdThemeUpgradeFixture must exceed the base versionCode"
            }
            variant.outputs.forEach { output ->
                output.versionCode.set(fixtureCode)
            }
        }
    }
}
dependencies {
    // AndroidX Core
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)

    // Compose
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.divkit.compose) {
        // Downloaded themes are local-only. Keep the app's direct OkHttp for diary sync.
        exclude(group = "io.coil-kt.coil3", module = "coil-network-okhttp")
        exclude(group = "io.coil-kt.coil3", module = "coil-network-okhttp-android")
        exclude(group = "io.coil-kt.coil3", module = "coil-network-core")
        exclude(group = "io.coil-kt.coil3", module = "coil-network-core-android")
    }
    // Coil core only, for the host local-only image interceptor.
    implementation(libs.coil.core)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)

    // Navigation
    implementation(libs.androidx.navigation.compose)

    // Hilt
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)

    // Network
    implementation(libs.okhttp)
    implementation(libs.gson)

    // Room
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // DataStore
    implementation(libs.datastore.preferences)

    // ZXing
    implementation(libs.zxing.android.embedded)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
