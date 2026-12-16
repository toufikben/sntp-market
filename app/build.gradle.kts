plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

import java.util.Properties

val secrets = Properties().apply {
    val f = rootProject.file("secrets.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val keystoreProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dz.sntp.market"
    compileSdk = 36

    defaultConfig {
        applicationId = "dz.sntp.market"
        minSdk = 24
        targetSdk = 36
        versionCode = 17
        versionName = "0.1.12"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        resourceConfigurations += listOf("ar", "fr", "en")

        // Empty by default: the app then runs from its offline seed and says so.
        buildConfigField("String", "SUPABASE_URL", "\"${secrets.getProperty("SUPABASE_URL", "")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${secrets.getProperty("SUPABASE_ANON_KEY", "")}\"")
        buildConfigField("String", "MARKET_SLUG", "\"${secrets.getProperty("MARKET_SLUG", "sntp-el-hamiz")}\"")
        // Zero means "not configured": debug builds use the stub signer, and a
        // release with no project number refuses to mint a real token instead of
        // silently sending an uncredible one.
        buildConfigField("String", "PLAY_INTEGRITY_PROJECT_NUMBER", "\"${secrets.getProperty("PLAY_INTEGRITY_PROJECT_NUMBER", "0")}\"")
        // Edition defaults for the public app. The admin flavor below overrides
        // both; the device id only ever arrives as a build-time property of a
        // personal admin build (never committed), defaulting to "no seed".
        buildConfigField("Boolean", "IS_ADMIN_APP", "false")
        buildConfigField("String", "ADMIN_DEVICE_ID", "\"\"")
    }

    flavorDimensions += "edition"
    productFlavors {
        // The store app. Everything the public binary must never contain - the
        // ad review queue UI, the PIN gate - lives in src/admin and is compiled
        // only into the flavor below, so the exclusion is at build time, not a
        // runtime if.
        create("public") {
            dimension = "edition"
        }
        // The owner's personal build: separate applicationId and signing (the
        // checked-in debug key - administrative power is still enforced by the
        // server role, so the signing only stops casual replacement confusion).
        // Never uploaded to Play; distributed by sideload from CI artifacts.
        create("admin") {
            dimension = "edition"
            applicationIdSuffix = ".admin"
            buildConfigField("Boolean", "IS_ADMIN_APP", "true")
            val seeded = ((findProperty("adminDeviceId") as? String) ?: "").filter { it.isLetterOrDigit() }
            buildConfigField("String", "ADMIN_DEVICE_ID", "\"$seeded\"")
        }
    }

    signingConfigs {
        // A checked-in debug key, so every CI run signs the same way. Without it
        // each runner generates a fresh key and "adb install -r" fails with
        // INSTALL_FAILED_UPDATE_INCOMPATIBLE. Debug keys are not secrets.
        create("debugFixed") {
            storeFile = rootProject.file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }

        if (keystoreProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.findByName("debugFixed")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // The emulator suite renders real composables; animations would make
        // every waitUntil a race. Disabling them is what the docs recommend for
        // Compose UI tests.
        animationsDisabled = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.profileinstaller)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)

    implementation(libs.play.services.location)
    implementation(libs.play.services.integrity)
    implementation(libs.android.billing)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
