plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.yan.familychat"
    compileSdk = 35

    val fcmWorkerUrl = (project.findProperty("FCM_WORKER_URL") as String?) ?: System.getenv("FCM_WORKER_URL") ?: ""
    val escapedFcmWorkerUrl = fcmWorkerUrl.replace("\\", "\\\\").replace("\"", "\\\"")

    defaultConfig {
        applicationId = "com.yan.familychat"
        minSdk = 24
        targetSdk = 35
        versionCode = 23
        versionName = "0.7.13"
        buildConfigField("String", "FCM_WORKER_URL", "\"$escapedFcmWorkerUrl\"")
    }

    // Optional release signing. Set ALL of these (environment variables or
    // Gradle properties) to sign release builds; if any is missing the
    // release build stays unsigned and debug/CI builds are unaffected.
    // Never commit a keystore or passwords to this public repository.
    //   FAMILY_CHAT_KEYSTORE_PATH      / familyChat.keystorePath
    //   FAMILY_CHAT_KEYSTORE_PASSWORD  / familyChat.keystorePassword
    //   FAMILY_CHAT_KEY_ALIAS          / familyChat.keyAlias
    //   FAMILY_CHAT_KEY_PASSWORD       / familyChat.keyPassword
    val releaseSigningValue = { envName: String, propertyName: String ->
        System.getenv(envName)?.takeIf { it.isNotBlank() }
            ?: (project.findProperty(propertyName) as String?)?.takeIf { it.isNotBlank() }
    }

    val releaseKeystorePath = releaseSigningValue("FAMILY_CHAT_KEYSTORE_PATH", "familyChat.keystorePath")
    val releaseKeystorePassword = releaseSigningValue("FAMILY_CHAT_KEYSTORE_PASSWORD", "familyChat.keystorePassword")
    val releaseKeyAlias = releaseSigningValue("FAMILY_CHAT_KEY_ALIAS", "familyChat.keyAlias")
    val releaseKeyPassword = releaseSigningValue("FAMILY_CHAT_KEY_PASSWORD", "familyChat.keyPassword")
    val hasReleaseSigning = releaseKeystorePath != null && releaseKeystorePassword != null &&
        releaseKeyAlias != null && releaseKeyPassword != null && file(releaseKeystorePath).exists()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    sourceSets {
        getByName("main") {
            res.srcDir(layout.buildDirectory.dir("generated/sounds/res"))
            res.srcDir(layout.buildDirectory.dir("generated/icons/res"))
        }
    }

}

// Sounds are Yan-provided mp3 files (tools/sounds-src, credits there),
// processed by tools/process_sounds.py and stored base64-encoded in
// app/src/main/sounds/*.mp3.b64 (the push tooling is text-only); decoded
// into res/raw at build time.
val decodeSounds = tasks.register<Exec>("decodeSounds") {
    val srcDir = layout.projectDirectory.dir("src/main/sounds")
    val outDir = layout.buildDirectory.dir("generated/sounds/res/raw")
    inputs.dir(srcDir)
    outputs.dir(outDir)
    commandLine(
        "python3", "-c",
        "import base64,pathlib,sys; src=pathlib.Path(sys.argv[1]); out=pathlib.Path(sys.argv[2]); out.mkdir(parents=True,exist_ok=True); [ (out/f.name[:-4]).write_bytes(base64.b64decode(f.read_text())) for f in sorted(src.glob('*.mp3.b64')) ]",
        srcDir.asFile.absolutePath, outDir.get().asFile.absolutePath
    )
}
tasks.named("preBuild") { dependsOn(decodeSounds) }
// Generated res/raw must exist before resource merging/linking.
tasks.matching {
    (it.name.startsWith("merge") || it.name.startsWith("process")) &&
        it.name.endsWith("Resources")
}.configureEach { dependsOn(decodeSounds) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-storage")
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Peer-to-peer WebRTC media engine (org.webrtc). Media goes directly
    // between the two phones, with Cloudflare TURN as relay fallback, so
    // calls no longer depend on LiveKit Cloud being reachable (VPN-free).
    // 125.6422.07 is the maintained webrtc-sdk build matching compileSdk 35.
    implementation("io.github.webrtc-sdk:android:125.6422.07")

    // Full emoji picker (categories, recents, skin-tone variants via
    // long-press). 1.6.0 is the newest line compatible with compileSdk 35
    // / current AGP (1.7 needs AGP 9.2+); device emoji font, no images.
    implementation("androidx.emoji2:emoji2-emojipicker:1.6.0")

    // Motion emoji: Noto Animated Emoji Lottie files (downloaded and
    // cached at runtime, static-emoji fallback). 6.6.10 matches the
    // Compose BOM 2024.12 line used here.
    implementation("com.airbnb.android:lottie-compose:6.6.10")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}

// Liquid Glass launcher foreground is a transparent PNG (Yan asked for
// a transparent-PNG design), stored base64 in app/src/main/icons
// (push tooling is text-only) and decoded into drawable-xxxhdpi.
val decodeIcons = tasks.register<Exec>("decodeIcons") {
    val srcDir = layout.projectDirectory.dir("src/main/icons")
    val outDir = layout.buildDirectory.dir("generated/icons/res/drawable-xxxhdpi")
    inputs.dir(srcDir)
    outputs.dir(outDir)
    commandLine(
        "python3", "-c",
        "import base64,pathlib,sys; src=pathlib.Path(sys.argv[1]); out=pathlib.Path(sys.argv[2]); out.mkdir(parents=True,exist_ok=True); [ (out/f.name[:-4]).write_bytes(base64.b64decode(f.read_text())) for f in sorted(src.glob('*.png.b64')) ]",
        srcDir.asFile.absolutePath, outDir.get().asFile.absolutePath
    )
}
tasks.named("preBuild") { dependsOn(decodeIcons) }
tasks.matching {
    (it.name.startsWith("merge") || it.name.startsWith("process")) &&
        it.name.endsWith("Resources")
}.configureEach { dependsOn(decodeIcons) }
