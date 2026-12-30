import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val pushResources = mapOf(
    "google_app_id" to "mouliFirebaseAppId",
    "google_api_key" to "mouliFirebaseApiKey",
    "gcm_defaultSenderId" to "mouliFirebaseSenderId",
    "project_id" to "mouliFirebaseProjectId",
).mapValues { (_, key) -> providers.gradleProperty(key).orNull?.takeIf { it.isNotBlank() } }
val pushEnabled = pushResources.values.any { it != null }
require(!pushEnabled || pushResources.values.all { it != null }) { "Provide the full set of Firebase app properties" }

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
    }
}
dependencies {
    implementation(project(":shared"))
    if (pushEnabled) {
        implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
        implementation("com.google.firebase:firebase-messaging")
    }

    implementation(libs.androidx.activity.compose)

    implementation(libs.compose.uiToolingPreview)
    debugImplementation(libs.compose.uiTooling)
}

android {
    namespace = "org.astravia.android"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    sourceSets {
        getByName("main").kotlin.srcDir(if (pushEnabled) "src/push/kotlin" else "src/local/kotlin")
        if (pushEnabled) {
            getByName("debug").manifest.srcFile("src/push/AndroidManifest.xml")
            getByName("release").manifest.srcFile("src/push/AndroidManifest.xml")
        }
    }
    defaultConfig {
        if (pushEnabled) pushResources.forEach { (name, value) -> resValue("string", name, requireNotNull(value)) }
        applicationId = "org.astravia.android"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = providers.gradleProperty("astraviaAndroidVersionCode").get().toInt()
        versionName = providers.gradleProperty("astraviaAndroidVersionName").get()
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    signingConfigs {
        create("release") {
            storeFile = providers.environmentVariable("ASTRAVIA_ANDROID_KEYSTORE_PATH").orNull?.let { file(it) }
            storePassword = providers.environmentVariable("ASTRAVIA_ANDROID_KEYSTORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("ASTRAVIA_ANDROID_KEY_ALIAS").orNull
            keyPassword = providers.environmentVariable("ASTRAVIA_ANDROID_KEY_PASSWORD").orNull
        }
    }
    splits {
        abi {
            // CI produces the arm64 installer; local Debug builds stay universal.
            isEnable = providers.gradleProperty("astraviaSplitApks").orElse("false").get().toBooleanStrict()
            reset()
            include(providers.gradleProperty("astraviaAndroidAbi").get())
            isUniversalApk = false
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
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
    buildFeatures {
        resValues = pushEnabled
        compose = true
    }
}

// Fail before packaging; an unsigned or freshly debug-signed APK cannot update the published app.
val releaseConfiguration = listOf(
    "ASTRAVIA_ANDROID_KEYSTORE_PATH",
    "ASTRAVIA_ANDROID_KEYSTORE_PASSWORD", "ASTRAVIA_ANDROID_KEY_ALIAS", "ASTRAVIA_ANDROID_KEY_PASSWORD"
).associateWith { providers.environmentVariable(it).orNull }
val validateAstraviaReleaseSigning = tasks.register("validateAstraviaReleaseSigning") {
    doLast {
        val missing = releaseConfiguration.filterValues { it.isNullOrEmpty() }.keys
        require(missing.isEmpty()) { "Missing Android release configuration: ${missing.joinToString()}" }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(validateAstraviaReleaseSigning)
}
