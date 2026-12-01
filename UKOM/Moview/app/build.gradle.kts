import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    id("androidx.navigation.safeargs.kotlin")
    id("kotlin-kapt")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.komputerkit.moview"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.komputerkit.moview"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        val localProps = Properties()
        val localPropsFile = rootProject.file("local.properties")
        if (localPropsFile.exists()) {
            localPropsFile.inputStream().use { stream ->
                localProps.load(stream)
            }
        }
        val midtransClientKey =
            (localProps.getProperty("MIDTRANS_CLIENT_KEY")
                ?: project.findProperty("MIDTRANS_CLIENT_KEY") as String?) ?: ""
        val midtransMerchantBaseUrl =
            (localProps.getProperty("MIDTRANS_MERCHANT_BASE_URL")
                ?: project.findProperty("MIDTRANS_MERCHANT_BASE_URL") as String?) ?: ""
        // NGROK_URL kosong = fallback ke 10.0.2.2 / 127.0.0.1 (adb reverse tetap jalan)
        // Isi misal: https://abcd-1234.ngrok-free.app (tanpa trailing slash)
        val ngrokUrl =
            (localProps.getProperty("NGROK_URL")
                ?: project.findProperty("NGROK_URL") as String?)?.trim()?.trimEnd('/') ?: ""

        // Facebook App ID, required by Instagram's "Share to Stories" intent (since Jan 2023).
        // Empty = fall back to Instagram's normal ACTION_SEND sheet (no App ID needed).
        val fbAppId =
            (localProps.getProperty("FB_APP_ID")
                ?: project.findProperty("FB_APP_ID") as String?)?.trim() ?: ""

        // Public Cloudflare Turnstile site key. Safe to embed in the app
        // (the secret key stays on the backend). Empty = widget hidden.
        val turnstileSiteKey =
            (localProps.getProperty("TURNSTILE_SITE_KEY")
                ?: project.findProperty("TURNSTILE_SITE_KEY") as String?)?.trim() ?: ""

        buildConfigField("String", "MIDTRANS_CLIENT_KEY", "\"$midtransClientKey\"")
        buildConfigField("String", "MIDTRANS_MERCHANT_BASE_URL", "\"$midtransMerchantBaseUrl\"")
        buildConfigField("String", "NGROK_URL", "\"$ngrokUrl\"")
        buildConfigField("String", "FB_APP_ID", "\"$fbAppId\"")
        buildConfigField("String", "TURNSTILE_SITE_KEY", "\"$turnstileSiteKey\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        buildConfig = true
        viewBinding = true
    }
}

dependencies {
    // Core Android
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.coordinatorlayout)
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    
    // Navigation Component
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    
    // Lifecycle & ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    
    // Fragment
    implementation(libs.androidx.fragment.ktx)
    
    // Glide for image loading
    implementation(libs.glide)
    kapt("com.github.bumptech.glide:compiler:4.16.0")
    implementation("com.github.bumptech.glide:okhttp3-integration:4.16.0")
    
    // Glide Transformations for blur effect
    implementation("jp.wasabeef:glide-transformations:4.3.0")
    
    // UCrop for image cropping
    implementation("com.github.yalantis:ucrop:2.2.8")
    
    // Retrofit for API calls
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    
    // Coroutines for async operations
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.7.3")
    
    // Firebase (google-services plugin)
    implementation(platform("com.google.firebase:firebase-bom:34.10.0"))
    
    // Google Sign-In
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    
    // Flexbox Layout
    implementation("com.google.android.flexbox:flexbox:3.0.0")

    // Midtrans Snap UI Kit
    implementation("com.midtrans:uikit:2.4.0-SANDBOX")

    // QR code generator
    implementation("com.google.zxing:core:3.5.3")

    // OTP pin-view (ready-made 6 boxes, JitPack)
    implementation("com.github.mukeshsolanki.android-otpview-pinview:otpview:3.1.0")
    
    // Testing
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}