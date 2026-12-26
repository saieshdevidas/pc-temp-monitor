import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.exists()) {
        versionPropsFile.inputStream().use { load(it) }
    }
}
val appVersionCode = versionProps.getProperty("VERSION_CODE", "1").toInt()
val appVersionName = versionProps.getProperty("VERSION_NAME", "1.0.0")

// Optional local-only Atomberg creds loaded from gitignored ../private-smart-home/.env (personal flavor ONLY)
val privateEnv = mutableMapOf<String, String>()
val privateEnvFile = rootProject.file("../private-smart-home/.env")
if (privateEnvFile.exists()) {
    privateEnvFile.readLines().forEach { raw ->
        val line = raw.trim()
        if (line.isNotEmpty() && !line.startsWith("#") && "=" in line) {
            val idx = line.indexOf('=')
            privateEnv[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
    }
}
fun envEsc(key: String, default: String = ""): String =
    (privateEnv[key] ?: default).replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "com.pctempmonitor.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pctempmonitor.app"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("commercial") {
            dimension = "edition"
            buildConfigField("boolean", "SMART_HOME_ENABLED", "false")
            resValue("string", "app_name", "PC Temp Monitor")
        }
        create("personal") {
            dimension = "edition"
            applicationIdSuffix = ".personal"
            versionNameSuffix = "-personal"
            buildConfigField("boolean", "SMART_HOME_ENABLED", "true")
            buildConfigField("String", "ATOMBERG_API_KEY", "\"${envEsc("ATOMBERG_API_KEY")}\"")
            buildConfigField("String", "ATOMBERG_REFRESH_TOKEN", "\"${envEsc("ATOMBERG_REFRESH_TOKEN")}\"")
            buildConfigField("String", "ATOMBERG_FAN_DEVICE_ID", "\"${envEsc("ATOMBERG_FAN_DEVICE_ID", "3c842793c388")}\"")
            resValue("string", "app_name", "PC Temp Monitor (Personal)")
        }
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (keystorePropsFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
        }
        create("personalShrunk") {
            initWith(getByName("release"))
            // Explicitly use debug keystore so SHA-1 matches Google Cloud OAuth Client for com.pctempmonitor.app.personal
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // WebSocket client
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Offline QR scanner
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

    // AdMob ads, UMP consent & Play Billing ONLY in commercial flavor (personal stays ad-free & unlocked)
    "commercialImplementation"("com.google.android.gms:play-services-ads:23.6.0")
    "commercialImplementation"("com.google.android.ump:user-messaging-platform:3.1.0")
    "commercialImplementation"("com.android.billingclient:billing-ktx:8.0.0")

    // Google Home APIs SDK (local Maven from home.android.sdk_1_12_0.zip) — shared by both flavors
    implementation("com.google.android.gms:play-services-home:17.12.0")
    implementation("com.google.android.gms:play-services-home-types:17.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Automated APK export: single clean file per flavor in <root>/output (overwrites previous)
val exportDir = rootProject.file("../output")

fun registerExportTask(taskName: String, assembleTask: String, flavor: String, buildType: String, apkName: String) {
    tasks.register(taskName) {
        dependsOn(assembleTask)
        doLast {
            exportDir.mkdirs()
            val src = layout.buildDirectory.file("outputs/apk/$flavor/$buildType/$apkName").get().asFile
            if (!src.exists()) {
                throw GradleException("Expected APK not found: ${src.absolutePath}")
            }
            val dest = File(exportDir, "pc-monitor-$flavor.apk")
            src.copyTo(dest, overwrite = true)
            println("Exported $flavor APK -> ${dest.name}")
        }
    }
}

registerExportTask(
    "exportCommercialRelease",
    "assembleCommercialRelease",
    "commercial",
    "release",
    "app-commercial-release.apk"
)
registerExportTask(
    "exportPersonalRelease",
    "assemblePersonalPersonalShrunk",
    "personal",
    "personalShrunk",
    "app-personal-personalShrunk.apk"
)
registerExportTask(
    "exportPersonalDebug",
    "assemblePersonalDebug",
    "personal",
    "debug",
    "app-personal-debug.apk"
)

tasks.register("exportCommercialBundle") {
    dependsOn("bundleCommercialRelease")
    doLast {
        if (!rootProject.file("keystore.properties").exists()) {
            throw GradleException("Release keystore.properties missing — refusing to export debug-signed AAB for Play Store.")
        }
        exportDir.mkdirs()
        val src = layout.buildDirectory.file("outputs/bundle/commercialRelease/app-commercial-release.aab").get().asFile
        if (!src.exists()) {
            throw GradleException("Expected AAB not found: ${src.absolutePath}")
        }
        val dest = File(exportDir, "pc-monitor-commercial.aab")
        src.copyTo(dest, overwrite = true)
        println("Exported signed Play Store AAB -> ${dest.name}")
    }
}
