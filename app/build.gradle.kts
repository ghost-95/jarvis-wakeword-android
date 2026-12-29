import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jarvis.wakeword"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.jarvis.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        getByName("debug") {
            val key = file("debug.keystore")
            if (key.exists()) storeFile = key
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("com.alphacephei:vosk-android:0.3.75")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.20.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.github.msnilsen:openwakeword-android:0.1.2")
    testImplementation("junit:junit:4.13.2")
}

// The voice-match model (29 MB) is downloaded at build time instead of kept in Git
val speakerModel = file("src/main/assets/speaker/campplus.onnx")
val fetchSpeakerModel by tasks.registering {
    outputs.file(speakerModel)
    doLast {
        if (!speakerModel.exists()) {
            speakerModel.parentFile.mkdirs()
            URI(
                "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                    "speaker-recongition-models/wespeaker_en_voxceleb_CAM++.onnx"
            ).toURL().openStream().use { input ->
                speakerModel.outputStream().use { input.copyTo(it) }
            }
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(speakerModel.readBytes())
            .joinToString("") { "%02x".format(it) }
        if (hash != "00eddc01af58afef93d870df1138e41711619b4b7c1c505b48106ee003daa833") {
            speakerModel.delete()
            throw GradleException("Speaker model download is damaged: $hash")
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(fetchSpeakerModel) }
