plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "gr.cuttingos.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "gr.cuttingos.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"
    }

    // Το κλειδί δεν μπαίνει ποτέ στο repo. Χωρίς αυτό βγαίνει ανυπόγραφο APK.
    val ks = System.getenv("COS_KEYSTORE")
    if (ks != null) signingConfigs.create("release") {
        storeFile = file(ks)
        storePassword = System.getenv("COS_KEYSTORE_PASS")
        keyAlias = "cuttingos"
        keyPassword = System.getenv("COS_KEYSTORE_PASS")
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        if (ks != null) signingConfig = signingConfigs.getByName("release")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.android.gms:play-services-fitness:21.2.0")
    // Το play-services φέρνει παλιό fragment, που χαλάει τα registerForActivityResult
    implementation("androidx.fragment:fragment:1.8.9")
    testImplementation("junit:junit:4.13.2")
}
