import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use(::load)
    }
}

val nextKeystoreFile = rootProject.file("next-keystore.properties")
val nextKeystore = Properties().apply {
    if (nextKeystoreFile.exists()) nextKeystoreFile.inputStream().use(::load)
}

android {
    namespace = "com.aksaxiterz.qrislistener"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aksaxiterz.qrislistener"
        minSdk = 26
        targetSdk = 35
        versionCode = 9
        versionName = "0.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appLabel"] = "Aksa QRIS Listener"
        buildConfigField(
            "String",
            "DEFAULT_WEBHOOK_URL",
            "\"https://aksaxiterz.com/api/payments/gopay-qris/notifications\"",
        )
        buildConfigField("boolean", "STAGING_LOOPBACK_ONLY", "false")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    testBuildType = "optimizedStaging"

    signingConfigs {
        create("next") {
            if (nextKeystoreFile.exists()) {
                storeFile = rootProject.file(nextKeystore.getProperty("storeFile"))
                storePassword = nextKeystore.getProperty("storePassword")
                keyAlias = nextKeystore.getProperty("keyAlias")
                keyPassword = nextKeystore.getProperty("keyPassword")
            }
        }
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            manifestPlaceholders["appLabel"] = "Aksa QRIS Staging"
            buildConfigField(
                "String",
                "DEFAULT_WEBHOOK_URL",
                "\"http://127.0.0.1:8087/api/payments/gopay-qris/notifications\"",
            )
            buildConfigField("boolean", "STAGING_LOOPBACK_ONLY", "true")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("optimizedStaging") {
            initWith(getByName("release"))
            isShrinkResources = true
            applicationIdSuffix = ".optimized.staging"
            versionNameSuffix = "-optimized-staging"
            signingConfig = signingConfigs.getByName("debug")
            manifestPlaceholders["appLabel"] = "Aksa QRIS Optimized Test"
            buildConfigField("String", "DEFAULT_WEBHOOK_URL", "\"http://127.0.0.1:8087/api/payments/gopay-qris/notifications\"")
            buildConfigField("boolean", "STAGING_LOOPBACK_ONLY", "true")
            matchingFallbacks += "release"
            testProguardFiles("test-proguard-rules.pro")
            proguardFile("optimized-staging-proguard-rules.pro")
        }
        create("next") {
            initWith(getByName("release"))
            isShrinkResources = true
            applicationIdSuffix = ".next"
            versionNameSuffix = "-next"
            manifestPlaceholders["appLabel"] = "Aksa QRIS Listener Baru"
            signingConfig = signingConfigs.getByName("next")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.work:work-testing:2.10.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
