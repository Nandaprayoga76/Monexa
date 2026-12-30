import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Baca konfigurasi dinamis (APP_NAME & API_BASE_URL) dari env atau android/local.properties.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

fun configValue(key: String, defaultValue: String): String {
    val envValue = System.getenv(key)?.trim().orEmpty()
    if (envValue.isNotEmpty()) return envValue
    val propValue = localProps.getProperty(key)?.trim().orEmpty()
    return propValue.ifEmpty { defaultValue }
}

fun escapeBuildConfigString(value: String): String {
    return value.replace("\\", "\\\\").replace("\"", "\\\"")
}

val appName = configValue("APP_NAME", "CashflowApp")
val demoF01Password = configValue("DEMO_F01_PASSWORD", "demo_f01-local-dev")
val demoBPassword = configValue("DEMO_B_PASSWORD", "demo_b-local-dev")
val debugApiBaseUrl = configValue("API_BASE_URL", "http://10.0.2.2:8000/api/").let { url ->
    if (url.endsWith("/")) url else "$url/"
}
val releaseApiBaseUrl = configValue("API_BASE_URL", "https://api.example.com/api/").let { url ->
    if (url.endsWith("/")) url else "$url/"
}

android {
    namespace = "com.cashflow.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cashflow.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "APP_NAME", "\"${escapeBuildConfigString(appName)}\"")
        buildConfigField("String", "DEMO_F01_PASSWORD", "\"${escapeBuildConfigString(demoF01Password)}\"")
        buildConfigField("String", "DEMO_B_PASSWORD", "\"${escapeBuildConfigString(demoBPassword)}\"")
        resValue("string", "app_name", appName)
    }

    buildTypes {
        debug {
            buildConfigField("String", "API_BASE_URL", "\"${escapeBuildConfigString(debugApiBaseUrl)}\"")
        }
        release {
            buildConfigField("String", "API_BASE_URL", "\"${escapeBuildConfigString(releaseApiBaseUrl)}\"")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
}

// Tolak build release bila API_BASE_URL tidak memakai HTTPS.
gradle.taskGraph.whenReady {
    val hasReleaseTask = allTasks.any { task ->
        task.path.startsWith(":app:") && task.name.contains("Release")
    }
    if (hasReleaseTask && !releaseApiBaseUrl.startsWith("https://")) {
        throw GradleException(
            "Build release wajib menggunakan API_BASE_URL berbasis HTTPS (nilai saat ini: $releaseApiBaseUrl)."
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.datastore.tink)
    implementation(libs.google.tink.android)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.retrofit.core)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
