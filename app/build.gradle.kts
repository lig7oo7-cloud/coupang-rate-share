plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingStore = providers.environmentVariable("SHARE_SIGNING_STORE")
val signingPassword = providers.environmentVariable("SHARE_SIGNING_PASSWORD")

android {
    namespace = "com.coupangrate.share"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.coupangrate.share"
        minSdk = 26
        targetSdk = 36
        val build = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toInt() ?: 1
        versionCode = build
        versionName = "1.0.$build"
    }

    signingConfigs {
        create("distribution") {
            signingStore.orNull?.let { storeFile = file(it) }
            storeType = "PKCS12"
            storePassword = signingPassword.orNull
            keyAlias = "distribution"
            keyPassword = signingPassword.orNull
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("distribution")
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
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.1.21")
}
