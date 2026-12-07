import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use(::load)
    }
}

fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val premiumApiUrls = localProperties.getProperty("PREMIUM_API_URLS")
    ?: System.getenv("PREMIUM_API_URLS")
    ?: "https://activation-server-production-29da.up.railway.app"


android {
    namespace = Configs.namespace
    compileSdk = Configs.compileSdk

    buildFeatures {
        buildConfig = true
        aidl = true
        compose = true
    }

    defaultConfig {
        applicationId = Configs.applicationId
        minSdk = Configs.minSdk
        targetSdk = Configs.targetSdk
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: Configs.versionCode
        versionName = System.getenv("VERSION_NAME") ?: Configs.versionName
        buildConfigField(
            "String",
            "PREMIUM_API_URLS",
            buildConfigString(premiumApiUrls)
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = true
        }
        create("release") {
            val keyPath = localProperties.getProperty("RELEASE_STORE_FILE")
            if (keyPath != null) {
                storeFile = file(keyPath)
                storePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
                keyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
                keyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")
            } else {
                // Fallback to debug signature for community contributors building a release
                storeFile = getByName("debug").storeFile
                storePassword = getByName("debug").storePassword
                keyAlias = getByName("debug").keyAlias
                keyPassword = getByName("debug").keyPassword
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
            enableV4Signing = true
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
        sourceCompatibility = Configs.javaVersion
        targetCompatibility = Configs.javaVersion
    }
    kotlinOptions {
        jvmTarget = Configs.jvmTarget
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    compileOnly("de.robv.android.xposed:api:82")
    implementation(project(":premium-api"))
    implementation("com.github.topjohnwu.libsu:core:6.0.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation("io.github.libxposed:api:102.0.0")
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

fun buildAdbCommand(adbPath: String, serial: String?, vararg args: String): List<String> =
    buildList {
        add(adbPath)
        if (!serial.isNullOrBlank()) {
            add("-s")
            add(serial)
        }
        addAll(args)
    }

fun runCommandCapture(command: List<String>, inheritOutput: Boolean = true): Pair<Int, String> {
    val process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .start()
    val output = StringBuilder()
    process.inputStream.bufferedReader().useLines { lines ->
        lines.forEach { line ->
            output.appendLine(line)
            if (inheritOutput) {
                println(line)
            }
        }
    }
    return process.waitFor() to output.toString()
}

tasks.register("installDebugStreamed") {
    group = "install"
    description = "Builds and installs the debug APK using streamed overwrite (adb install -r --no-incremental) to preserve app data and LSPosed activation."
    dependsOn("assembleDebug")

    doLast {
        val adbPath = android.adbExecutable.absolutePath
        val serial = System.getenv("ANDROID_SERIAL")?.takeIf { it.isNotBlank() }
        val appApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        if (!appApk.isFile) {
            throw GradleException("Debug APK not found: ${appApk.absolutePath}")
        }
        val cmd = buildAdbCommand(adbPath, serial, "install", "-r", "--no-incremental", appApk.absolutePath)
        val (exitCode, output) = runCommandCapture(cmd)
        if (exitCode != 0) {
            throw GradleException("Streamed install failed (exit $exitCode):\n$output")
        }
    }
}

tasks.register("runDebugAndroidTestKeepApp") {
    group = "verification"
    description = "Runs debug androidTests via streamed overwrite install + am instrument without uninstalling ${Configs.applicationId}."
    dependsOn("assembleDebug", "assembleDebugAndroidTest")

    doLast {
        val adbPath = android.adbExecutable.absolutePath
        val serial = System.getenv("ANDROID_SERIAL")?.takeIf { it.isNotBlank() }
        val appApk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        val testApk = layout.buildDirectory.file("outputs/apk/androidTest/debug/app-debug-androidTest.apk").get().asFile
        if (!appApk.isFile) {
            throw GradleException("Debug APK not found: ${appApk.absolutePath}")
        }
        if (!testApk.isFile) {
            throw GradleException("Debug androidTest APK not found: ${testApk.absolutePath}")
        }

        val testPackage = "${Configs.applicationId}.test"
        val runner = "$testPackage/androidx.test.runner.AndroidJUnitRunner"
        val testClassFilter = (project.findProperty("testClass") as? String)?.takeIf { it.isNotBlank() }
            ?: (project.findProperty("android.testInstrumentationRunnerArguments.class") as? String)?.takeIf { it.isNotBlank() }

        val (appInstallCode, appInstallOut) = runCommandCapture(
            buildAdbCommand(adbPath, serial, "install", "-r", "--no-incremental", appApk.absolutePath),
        )
        if (appInstallCode != 0) {
            throw GradleException("Failed to install debug APK (exit $appInstallCode):\n$appInstallOut")
        }

        val (testInstallCode, testInstallOut) = runCommandCapture(
            buildAdbCommand(adbPath, serial, "install", "-r", "--no-incremental", testApk.absolutePath),
        )
        if (testInstallCode != 0) {
            throw GradleException("Failed to install debug androidTest APK (exit $testInstallCode):\n$testInstallOut")
        }

        val instrumentArgs = buildList {
            add("shell")
            add("am")
            add("instrument")
            add("-w")
            if (testClassFilter != null) {
                add("-e")
                add("class")
                add(testClassFilter)
            }
            add(runner)
        }

        val (exitCode, output) = try {
            runCommandCapture(buildAdbCommand(adbPath, serial, *instrumentArgs.toTypedArray()))
        } finally {
            // Only remove the test APK; keep the main app installed so user config and LSPosed activation stay intact.
            runCommandCapture(
                buildAdbCommand(adbPath, serial, "uninstall", testPackage),
                inheritOutput = false,
            )
        }

        val hasFailures = output.contains("FAILURES!!!") ||
            output.contains("INSTRUMENTATION_FAILED") ||
            output.contains("Process crashed") ||
            !output.contains("OK (")
        if (exitCode != 0 || hasFailures) {
            throw GradleException("Instrumentation tests failed (exit $exitCode).")
        }
    }
}
