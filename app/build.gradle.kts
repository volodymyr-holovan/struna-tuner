import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Signing: CI passes env vars; locally keystore.properties (git-ignored) is used.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)

// Version: CI passes VERSION_CODE (GitHub run number); local builds default to 1.
val versionCodeValue = (System.getenv("VERSION_CODE") ?: "1").toInt()

android {
    namespace = "com.volodymyrholovan.struna"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.volodymyrholovan.struna"
        minSdk = 26
        targetSdk = 36
        versionCode = versionCodeValue
        versionName = "1.0.$versionCodeValue"
        buildConfigField("String", "UPDATE_REPO", "\"volodymyr-holovan/struna-tuner\"")
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("STRUNA_KEYSTORE_PATH", "storeFile")
            if (storePath != null) {
                storeFile = File(storePath).takeIf { it.isAbsolute } ?: rootProject.file(storePath)
                storePassword = signingValue("STRUNA_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = signingValue("STRUNA_KEY_ALIAS", "keyAlias")
                keyPassword = signingValue("STRUNA_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile != null) signingConfig = rel
        }
    }

    buildFeatures { buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
