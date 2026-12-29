import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The key that signs the APK. Every build must use the SAME key, otherwise the phone refuses to
// install it over the older version ("App not installed"). The key is never stored in the project:
// GitHub gets it from Secrets (environment variables), and a PC build reads keystore.properties.
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun signingValue(env: String, key: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(key)

android {
    namespace = "com.abolfazl.onlineradios"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.abolfazl.onlineradios"
        minSdk = 24
        targetSdk = 34
        versionCode = 26
        versionName = "2.12"
        // English and Persian; this drops the other translations that libraries bring along.
        resourceConfigurations += listOf("en", "fa")
    }

    signingConfigs {
        val storePath = signingValue("KEYSTORE_FILE", "storeFile")
        if (storePath != null) {
            create("fixed") {
                storeFile = rootProject.file(storePath)
                storePassword = signingValue("KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("KEY_PASSWORD", "keyPassword")
                    ?: signingValue("KEYSTORE_PASSWORD", "storePassword")
            }
        }
    }

    buildTypes {
        release {
            // Shrinks the code and resources: a much smaller APK than the debug one.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the key (a quick local test) the debug key is used, so the APK still installs.
            signingConfig = signingConfigs.findByName("fixed") ?: signingConfigs.getByName("debug")
        }
        debug {
            signingConfigs.findByName("fixed")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")
    implementation("com.google.guava:guava:33.2.1-android")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("androidx.work:work-runtime:2.9.1")
    implementation("androidx.browser:browser:1.8.0")
    // For the cloud backup: GitHub needs the PATCH request, which Android's built-in HTTP class cannot send.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

// Guava already contains this class; this avoids a "duplicate class" error with WorkManager.
configurations.all {
    exclude(group = "com.google.guava", module = "listenablefuture")
}
