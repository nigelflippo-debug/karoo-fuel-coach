import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

// Release signing key, kept outside the repo. Path overridable with FUEL_COACH_SIGNING.
// Without it, release builds fall back to the debug key (fine for your own Karoo, but
// such APKs can't update a published install). scripts/release-fuel-coach.sh refuses
// to publish without the real key.
val signingProps = Properties().apply {
    val f = file(
        System.getenv("FUEL_COACH_SIGNING")
            ?: "${System.getProperty("user.home")}/.config/karoo-signing/fuel-coach-release.properties",
    )
    if (f.isFile) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.karooext.fuelcoach"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // Permanent: changing it makes a different app, and installs lose their settings.
        applicationId = "io.github.nigelflippo_debug.fuelcoach"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Bump both on every release: Karoo uses versionCode to decide whether to update.
        versionCode = 13
        versionName = "0.9.0"
    }

    signingConfigs {
        if (signingProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Same key as release when present, so a debug build can update a published install.
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = false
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
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.timber)

    testImplementation(libs.junit)
}
