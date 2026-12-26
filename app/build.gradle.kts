import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun secret(env: String, key: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProperties.getProperty(key)

val storePath = secret("ANDROID_KEYSTORE_PATH", "storeFile")
val releaseTag = System.getenv("GITHUB_REF_NAME")?.takeIf { it.matches(Regex("""v\d+\.\d+\.\d+""")) }
val appVersion = releaseTag?.removePrefix("v") ?: "1.0.0"

android {
    namespace = "com.example.idm"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.idm"
        minSdk = 26
        targetSdk = 35
        // 1.2.3 menjadi 10203 sehingga rilis baru selalu bisa menimpa yang lama.
        versionCode = appVersion.split(".").map { it.toInt() }.let { it[0] * 10_000 + it[1] * 100 + it[2] }
        versionName = appVersion
    }

    signingConfigs {
        if (storePath != null) {
            create("release") {
                storeFile = rootProject.file(storePath)
                storePassword = secret("ANDROID_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = secret("ANDROID_KEY_ALIAS", "keyAlias")
                keyPassword = secret("ANDROID_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.savedstate)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.ktx)
    implementation(libs.datastore)
    implementation(libs.documentfile)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.work)
    ksp(libs.hilt.work.compiler)
    implementation(libs.okhttp)
    implementation(libs.coroutines)

    testImplementation(libs.junit)
    testImplementation(libs.mockwebserver)
}
