import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

abstract class PrepareSntchSharedSources : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFiles: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun copySources() {
        project.copy {
            from(sourceFiles)
            into(outputDirectory)
        }
    }
}

val sntchSharedSourcesDir = layout.buildDirectory.dir("generated/sntchSharedSources")
val prepareSntchSharedSources = tasks.register<PrepareSntchSharedSources>("prepareSntchSharedSources") {
    sourceFiles.from(fileTree("../app/src/main/java") {
        include(
            "com/sntch/app/data/ControllerApi.kt",
            "com/sntch/app/data/Enrollment.kt",
            "com/sntch/app/data/HardwareV2Api.kt",
            "com/sntch/app/data/SessionWifiConnector.kt",
            "com/sntch/app/data/SessionWifiPermissionPolicy.kt",
            "com/sntch/app/data/V2Transport.kt",
            "com/sntch/app/data/Wire.kt",
            "com/sntch/app/ui/QrPayloadParsers.kt",
        )
    })
    outputDirectory.set(sntchSharedSourcesDir)
}

tasks.configureEach {
    if (name.startsWith("compile") && name.endsWith("Kotlin")) {
        dependsOn(prepareSntchSharedSources)
    }
}

android {
    namespace = "com.sntch.diagnostics"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.sntch.diagnostics"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1"
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.java?.addGeneratedSourceDirectory(prepareSntchSharedSources) {
            it.outputDirectory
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
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation("androidx.compose.ui:ui:1.9.5")
    implementation("androidx.compose.ui:ui-tooling-preview:1.9.5")
    implementation("androidx.compose.foundation:foundation:1.9.5")
    implementation("androidx.compose.material3:material3:1.3.2")
    debugImplementation("androidx.compose.ui:ui-tooling:1.9.5")

    implementation("androidx.camera:camera-core:1.4.2")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
    implementation("androidx.camera:camera-view:1.4.2")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.json:json:20240303")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
}
