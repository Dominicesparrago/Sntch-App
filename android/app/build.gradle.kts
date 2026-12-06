import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// AGP 9 compiles Kotlin itself (built-in Kotlin support), so applying
// org.jetbrains.kotlin.android here would register a duplicate `kotlin`
// extension. Only the Compose compiler plugin and KSP are applied on top of AGP.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.sntch.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.sntch.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 15
        versionName = "2.0.12"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric needs the merged resources and the real debug manifest to
        // launch MainActivity and render Compose off-device.
        unitTests.isIncludeAndroidResources = true
    }

    // Release signing is configured outside the build script so the passwords
    // are not committed. Put them in android/keystore.properties:
    //
    //   storeFile=../keystore.jks
    //   storePassword=...
    //   keyAlias=sntch
    //   keyPassword=...
    //
    // or export SNTCH_STORE_PASSWORD / SNTCH_KEY_PASSWORD / SNTCH_KEY_ALIAS.
    // Without them the release build still works, it is just left unsigned.
    val keystoreProperties = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    val storePass = keystoreProperties.getProperty("storePassword")
        ?: System.getenv("SNTCH_STORE_PASSWORD")
    val keyAliasName = keystoreProperties.getProperty("keyAlias")
        ?: System.getenv("SNTCH_KEY_ALIAS")
    val keyPass = keystoreProperties.getProperty("keyPassword")
        ?: System.getenv("SNTCH_KEY_PASSWORD")
    val keystorePath = keystoreProperties.getProperty("storeFile") ?: "../keystore.jks"
    val keystoreFile = file(keystorePath)
    val canSign = keystoreFile.exists() && !storePass.isNullOrBlank() &&
        !keyAliasName.isNullOrBlank() && !keyPass.isNullOrBlank()

    signingConfigs {
        if (canSign) {
            create("release") {
                storeFile = keystoreFile
                storePassword = storePass
                this.keyAlias = keyAliasName
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
            isMinifyEnabled = false
        }
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles("proguard-rules.pro")
            if (canSign) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")

    // Compose UI. Versions are explicit (not a BOM) so the compiler plugin
    // shipped with Kotlin 2.2.10 is the only moving part.
    implementation("androidx.compose.ui:ui:1.9.5")
    implementation("androidx.compose.ui:ui-tooling-preview:1.9.5")
    implementation("androidx.compose.foundation:foundation:1.9.5")
    implementation("androidx.compose.material3:material3:1.3.2")
    implementation("androidx.compose.animation:animation:1.9.5")
    debugImplementation("androidx.compose.ui:ui-tooling:1.9.5")

    // Two separate navigation graphs.
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Offline cache + durable outbox.
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.work:work-runtime-ktx:2.10.5")

    // Classroom pairing QR (scan) and the session join QR (generate).
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")

    testImplementation("junit:junit:4.13.2")
    // Real org.json for JVM tests and main code: the android.jar stub returns nulls.
    implementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    // Visual verification with no device: Robolectric rasterises the real
    // Compose tree to PNGs. See docs/TESTING.md.
    testImplementation("org.robolectric:robolectric:4.17")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.compose.ui:ui-test-junit4:1.9.5")
    debugImplementation("androidx.compose.ui:ui-test-manifest:1.9.5")
}
