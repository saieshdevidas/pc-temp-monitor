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
    compileSdk = 35

    defaultConfig {
        applicationId = "com.pctempmonitor.app"
        minSdk = 26
        targetSdk = 35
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

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with debug config locally so commercialRelease APK is immediately installable for testing
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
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
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // WebSocket client
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Offline QR scanner
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.zxing:core:3.5.3")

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
    "exportPersonalDebug",
    "assemblePersonalDebug",
    "personal",
    "debug",
    "app-personal-debug.apk"
)
