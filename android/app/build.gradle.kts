plugins { id("com.android.application") }

android {
    namespace = "io.github.edname.ledmatrix"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.edname.ledmatrix" // never change: F-Droid and installed apps depend on it
        minSdk = 29 // AnimatedImageDrawable for the GIF previews (28+)
        targetSdk = 36
        // Release: bump both, add fastlane/metadata/android/en-US/changelogs/<versionCode>.txt, tag vX.Y.Z.
        versionCode = 10
        versionName = "0.8.0-beta2"
    }

    buildTypes {
        release {
            // Reproducible builds: do not embed git state. Signed afterwards by scripts/release.sh (docs/release.md).
            vcsInfo.include = false
            isMinifyEnabled = false // no dependencies, the APK is small
        }
    }

    // F-Droid: no Google-encrypted dependency metadata blob in the APK/AAB.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions { unitTests.isReturnDefaultValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
