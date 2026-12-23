import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing is read from an UNTRACKED keystore.properties at the repo root (see
// keystore.properties.example). If it's absent, `release` builds unsigned — Studio's
// "Generate Signed Bundle" still works independently.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply { if (keystorePropsFile.exists()) load(FileInputStream(keystorePropsFile)) }

android {
    namespace = "com.openzeekr.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.openzeekr.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 25
        versionName = "0.3.2"
        // App-global secrets are baked in :core (SecretsConfig + BuildConfig live there).
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                keystoreProps.getProperty("storeType")?.let { storeType = it } // e.g. PKCS12 for a .p12
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropsFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    // Compose compiler is now configured by the kotlin.plugin.compose Gradle plugin (Kotlin 2.0+),
    // so the old composeOptions.kotlinCompilerExtensionVersion is gone.
    lint {
        // Same policy in :app, :core and :wear. See "Lint policy" in the root build.gradle.kts.
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        disable += "GradleDependency"
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // BouncyCastle bcprov + bcpkix (pulled in transitively via :core) ship these.
        resources.excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        resources.excludes += "/META-INF/versions/**/OSGI-INF/**"
        resources.excludes += "/META-INF/*.SF"
        resources.excludes += "/META-INF/*.DSA"
        resources.excludes += "/META-INF/*.RSA"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")

    // Shared BLE/DK/crypto/cloud logic (also carries okhttp/retrofit/serialization/
    // security-crypto/bouncycastle transitively via `api`).
    implementation(project(":core"))

    // Wireless Android Auto manipulator (ported Java service + protobuf AA messages +
    // Waze police HUD). Driven by the "Android Auto" Compose tab (AndroidAutoScreen).
    implementation(project(":aa"))

    // Compose 1.8 (brings the new semantics-based autofill that can SAVE logins, #31). Bump to the
    // latest 1.8+ BOM your Studio/AndroidX offers if this one lags.
    val composeBom = platform("androidx.compose:compose-bom:2025.06.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.1")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Map (free, no API key): MapLibre GL + OpenFreeMap tiles. Used for the parked-car
    // location; turn-by-turn navigation is handed off to the phone's nav app via deeplink.
    implementation("org.maplibre.gl:android-sdk:11.13.5")

    // Wear Data Layer — clones the digital key to the paired watch on request.
    implementation("com.google.android.gms:play-services-wearable:18.2.0")

    // Home-screen quick-action widgets (Lock/Unlock/Sentry/Trunk/Charge port). Jetpack Glance renders
    // the widget with a Compose-like API and runs each button tap through an ActionCallback.
    implementation("androidx.glance:glance-appwidget:1.1.1")
}
