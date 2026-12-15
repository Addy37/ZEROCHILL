plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("androidx.baselineprofile")
    id("com.google.gms.google-services")
}

// Keep existing 6.x builds on their configured backend, but never package a 7.x
// build against the old account project or without the low-traffic behavior.
val appVersionName = System.getenv("APP_VERSION_NAME") ?: "6.0.1"
val developerToolkit = providers.gradleProperty("zerochillDeveloperToolkit").orNull == "true"
val zerochill7Build = appVersionName.startsWith("7.")
val zerochillV7Traffic = System.getenv("ZEROCHILL_V7_TRAFFIC")?.equals("true", ignoreCase = true) == true
if (zerochill7Build) {
    require(zerochillV7Traffic) {
        "ZEROCHILL 7.x builds must enable ZEROCHILL_V7_TRAFFIC and target New Zerochill"
    }
}
if (zerochillV7Traffic) {
    require(System.getenv("SUPABASE_URL") == "https://aavjpykssueavbseqdlf.supabase.co") {
        "ZEROCHILL_V7_TRAFFIC requires the separately tested New Zerochill backend URL"
    }
    require(!System.getenv("SUPABASE_PUBLISHABLE_KEY").isNullOrBlank()) {
        "ZEROCHILL_V7_TRAFFIC requires the New Zerochill publishable client key"
    }
    for (endpoint in listOf("SOURCE_CONFIG_ENDPOINT", "FEEDBACK_ENDPOINT")) {
        val url = System.getenv(endpoint).orEmpty().trim()
        require(url.isEmpty() || url.startsWith("https://aavjpykssueavbseqdlf.supabase.co/functions/v1/")) {
            "ZEROCHILL_V7_TRAFFIC cannot use an old Supabase $endpoint URL"
        }
        if (zerochill7Build) {
            require(url.isNotEmpty()) {
                "ZEROCHILL 7.x builds require a New Zerochill $endpoint"
            }
        }
    }
    if (zerochill7Build) {
        require(System.getenv("FEEDBACK_ANON_KEY") == System.getenv("SUPABASE_PUBLISHABLE_KEY")) {
            "ZEROCHILL 7.x feedback must use the same New Zerochill publishable key"
        }
    }
}

android {
    namespace = "com.webapp.crazyshit"
    compileSdk = 36

    buildFeatures {
        buildConfig = true
        compose = true
    }

    defaultConfig {
        // Keep the existing release application ID so stable releases upgrade the main app.
        applicationId = "com.addy37.crazyshitunofficial"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("APP_VERSION_CODE")?.toIntOrNull() ?: 6_000_001
        versionName = appVersionName
        buildConfigField("boolean", "SHITTOK_POOL_DIAGNOSTICS", System.getenv("SHITTOK_POOL_DIAGNOSTICS") ?: "false")
        buildConfigField("boolean", "ZEROCHILL_V7_TRAFFIC", zerochillV7Traffic.toString())
        buildConfigField("String", "SOURCE_REVISION", "\"${System.getenv("ZEROCHILL_SOURCE_SHA") ?: "local"}\"")
        buildConfigField(
            "String",
            "FEEDBACK_ENDPOINT",
            "\"${System.getenv("FEEDBACK_ENDPOINT") ?: ""}\""
        )
        buildConfigField(
            "String",
            "FEEDBACK_ANON_KEY",
            "\"${System.getenv("FEEDBACK_ANON_KEY") ?: ""}\""
        )
        buildConfigField("String", "ANALYTICS_V2_ENDPOINT",
            "\"${if (zerochillV7Traffic) "" else (System.getenv("ANALYTICS_V2_ENDPOINT") ?: "https://fketutffusxgjxjlckci.supabase.co/functions/v1/analytics-ingest-v2")}\"")
        buildConfigField(
            "String",
            "ANALYTICS_ENDPOINT",
            "\"${if (zerochillV7Traffic) "" else (System.getenv("ANALYTICS_ENDPOINT") ?: "https://fketutffusxgjxjlckci.supabase.co/functions/v1/analytics-ingest")}\""
        )
        buildConfigField(
            "String",
            "ACCOUNT_SUPABASE_URL",
            "\"${System.getenv("SUPABASE_URL") ?: "https://fketutffusxgjxjlckci.supabase.co"}\""
        )
        buildConfigField(
            "String",
            "ACCOUNT_SUPABASE_PUBLISHABLE_KEY",
            "\"${System.getenv("SUPABASE_PUBLISHABLE_KEY") ?: ""}\""
        )
        buildConfigField(
            "String",
            "SOURCE_CONFIG_ENDPOINT",
            "\"${System.getenv("SOURCE_CONFIG_ENDPOINT") ?: ""}\""
        )
        buildConfigField(
            "String",
            "SOURCE_CONFIG_PUBLISHABLE_KEY",
            "\"${System.getenv("SUPABASE_PUBLISHABLE_KEY") ?: ""}\""
        )
    }

    val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    val releaseKeystorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
    val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
    val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")

    if (
        releaseKeystorePath != null &&
        releaseKeystorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null
    ) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Betas remain side-by-side with stable while using the same persistent signing key.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", if (developerToolkit) "ZeroChill Toolkit" else "ZeroChill Beta")
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
            if (developerToolkit) {
                applicationIdSuffix = ".dev.toolkit"
                signingConfig = signingConfigs.getByName("debug")
            }
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
    }

    if (developerToolkit) {
        sourceSets.getByName("debug") {
            manifest.srcFile("src/toolkit/AndroidManifest.xml")
            java.srcDir("src/toolkit/java")
        }
        sourceSets.getByName("testDebug").java.srcDir("src/toolkitTest/java")
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

if (developerToolkit) {
    // This offline application ID has no Firebase registration.
    tasks.matching { it.name == "processDebugGoogleServices" }.configureEach { enabled = false }
    val visualMode = providers.gradleProperty("zerochillVisualMode").orElse("verify").get()
    require(visualMode in setOf("record", "compare", "verify")) { "Invalid zerochillVisualMode: $visualMode" }
    tasks.withType<org.gradle.api.tasks.testing.Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        // Filter before Gradle creates workers so the focused suite retains per-class isolation.
        include("**/*ScreenshotTest.class", "**/ShowsEpisodeRangesTest.class")
        val baselines = file("src/toolkitTest/screenshots")
        if (visualMode != "record") inputs.dir(baselines)
        val visualEvidence = layout.buildDirectory.dir("outputs/developer-toolkit/visual").get().asFile
        outputs.dir(visualEvidence)
        outputs.upToDateWhen { false }
        systemProperty("zerochill.visual.baselines", baselines.absolutePath)
        systemProperty("roborazzi.test.$visualMode", "true")
        systemProperty("roborazzi.compare.output.dir", visualEvidence.resolve("comparison").absolutePath)
        systemProperty("roborazzi.result.dir", visualEvidence.resolve("results").absolutePath)
        workingDir(projectDir)
        doFirst { visualEvidence.deleteRecursively() }
    }
}

// Native Robolectric fixtures retain resources across classes. Bound each test worker
// lifetime as well as its heap; every test still runs. This does not change the APK.
// A class gets its own JVM: native font ZIP filesystems and interrupted loader
// threads must not survive into another class (Robolectric 4.16 resource isolation).
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    // Robolectric Android 16 fixtures require Java 21; app bytecode still targets Java 17.
    javaLauncher.set(javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(21))
    })
    maxHeapSize = "1g"
    maxParallelForks = 2
    forkEvery = 1
    // Android SDK fixtures must come from Maven Central. The default Robolectric
    // artifact endpoint intermittently fails on clean CI runners.
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation(platform("com.google.firebase:firebase-bom:35.1.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-installations")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.16")
    if (developerToolkit) {
        add("testDebugImplementation", "io.github.takahirom.roborazzi:roborazzi:1.60.0")
    }
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.core:core:1.15.0")
    implementation("androidx.webkit:webkit:1.17.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.2.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.work:work-runtime:2.11.2")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("org.jsoup:jsoup:1.23.1")
    // Android has no platform WebSocket client. Use the existing HTTP stack for REST.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("com.github.bumptech.glide:avif-integration:4.16.0")

    baselineProfile(project(":baselineprofile"))

    val media3Version = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-common-ktx:$media3Version")
    implementation("androidx.media3:media3-exoplayer-hls:$media3Version")
    implementation("androidx.media3:media3-exoplayer-dash:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")
    implementation("androidx.media3:media3-inspector-frame:$media3Version")
    // Media3 remains primary; LibVLC handles legacy ASF/WMV and unsupported containers.
    implementation("org.videolan.android:libvlc-all:3.7.7")
}

baselineProfile {
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}
