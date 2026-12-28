plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val store = System.getenv("RELEVANCE_ANDROID_KEYSTORE")

android {
    namespace = "pw.digga.relevance"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "pw.digga.relevance"
        minSdk = 26
        targetSdk = 36
        // 1.2.3 is 10203; the app compares release tags the same way, and a test checks that both fit together.
        // Both are written out because F-Droid reads them from here.
        versionName = "1.3.0"
        versionCode = 10300
    }
    // "github" is the download from relevance.digga.pw and updates itself. "fdroid" leaves that to F-Droid,
    // asks before it installs anything, and has no logos of other projects.
    flavorDimensions += "from"
    productFlavors {
        create("github") {
            isDefault = true
            buildConfigField("boolean", "FDROID", "false")
        }
        create("fdroid") { buildConfigField("boolean", "FDROID", "true") }
    }
    // F-Droid builds the app again and compares: nothing may be in the file that only one of the two knows
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    signingConfigs {
        if (store != null) create("release") {
            storeFile = file(store)
            storePassword = System.getenv("RELEVANCE_ANDROID_KEYSTORE_PASSWORD")
            keyAlias = "relevance"
            keyPassword = System.getenv("RELEVANCE_ANDROID_KEYSTORE_PASSWORD")
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            vcsInfo.include = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("io.coil-kt.coil3:coil-compose:3.7.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.7.0")
    // live build logs
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // GitHub takes secrets only sealed with Curve25519, which Android doesn't have
    implementation("org.bouncycastle:bcprov-jdk18on:1.82")
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
}
