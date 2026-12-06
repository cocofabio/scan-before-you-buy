import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

fun siwsDomain(): String {
    val raw = (
        localProperties.getProperty("siws.domain")
            ?: System.getenv("SIWS_DOMAIN")
            ?: "cocofabio.github.io"
        ).trim().lowercase()
    return if (raw.matches(Regex("[a-z0-9.-]{1,253}"))) raw else "cocofabio.github.io"
}

fun proxyBaseUrl(): String {
    val fromLocal = localProperties.getProperty("proxy.base.url")?.trim().orEmpty()
    val fromEnv = System.getenv("PROXY_BASE_URL")?.trim().orEmpty()
    val raw = when {
        fromLocal.isNotEmpty() -> fromLocal
        fromEnv.isNotEmpty() -> fromEnv
        else -> "https://proxy.example.invalid"
    }
    val cleaned = raw
        .replace("\"", "")
        .replace("\\", "")
        .replace("\n", "")
        .replace("\r", "")
        .trim()
        .trimEnd('/')
    return if (cleaned.startsWith("https://") && cleaned.length in 12..200) {
        cleaned
    } else {
        "https://proxy.example.invalid"
    }
}

android {
    namespace = "com.scanbeforeyoubuy"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.scanbeforeyoubuy"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        buildConfigField("String", "PROXY_BASE_URL", "\"${proxyBaseUrl()}\"")
        buildConfigField(
            "String",
            "DEFAULT_RPC_URL",
            "\"https://api.mainnet-beta.solana.com\"",
        )
        buildConfigField("String", "SIWS_DOMAIN", "\"${siwsDomain()}\"")
        buildConfigField(
            "String",
            "MWA_IDENTITY_URI",
            "\"https://cocofabio.github.io/scan-before-you-buy\"",
        )
        buildConfigField(
            "String",
            "MWA_ICON_URI",
            "\"https://cocofabio.github.io/scan-before-you-buy/icon.png\"",
        )
    }

    signingConfigs {
        create("release") {
            val store = localProperties.getProperty("release.store.file")?.trim().orEmpty()
            if (store.isNotEmpty()) {
                storeFile = file(store)
                storePassword = localProperties.getProperty("release.store.password")
                keyAlias = localProperties.getProperty("release.key.alias")
                keyPassword = localProperties.getProperty("release.key.password")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val store = localProperties.getProperty("release.store.file")?.trim().orEmpty()
            if (store.isNotEmpty()) {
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE*"
            excludes += "/META-INF/NOTICE*"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing)
    implementation(libs.mwa.clientlib.ktx)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.android)
}

ksp {
    arg("room.generateKotlin", "true")
}
