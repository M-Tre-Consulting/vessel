plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "it.mtreconsulting.vessel"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "it.mtreconsulting.vessel"
        minSdk = 36
        targetSdk = 36
        // The release workflow derives both from the tag.
        versionName = providers.gradleProperty("versionName").getOrElse("0.1.0")
        versionCode = versionName!!.split('.').map { it.toInt() }.let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }
        ndk { abiFilters += "arm64-v8a" }
        // The helper runs inside the machines. It is a complete program, so the version only has to exist in the NDK.
        externalNativeBuild { cmake { arguments += "-DANDROID_PLATFORM=android-35" } }
    }
    ndkVersion = "28.2.13676358"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    val keystore = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    // Only the Java emulator is used, never its pty library.
    packaging { jniLibs.excludes += "**/libtermux.so" }
    buildFeatures { compose = true; aidl = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin.compilerOptions.optIn.addAll(
    "androidx.compose.material3.ExperimentalMaterial3Api",
    "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
    "androidx.compose.animation.ExperimentalSharedTransitionApi",
    "androidx.compose.ui.text.ExperimentalTextApi",
)
dependencies {
    compileOnly(project(":avf-stubs"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.animation:animation")
    implementation("com.materialkolor:material-kolor:5.0.1")
    implementation("com.termux.termux-app:terminal-emulator:0.118.0")
    implementation("androidx.activity:activity-compose:1.12.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
}
