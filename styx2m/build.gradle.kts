import io.github.klahap.dotenv.DotEnvBuilder

plugins {
    alias(libs.plugins.multiplatform)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.android.application)
    alias(libs.plugins.buildConfig)
    alias(libs.plugins.dotenv)
    alias(libs.plugins.kotlinx.serialization)
    alias(libs.plugins.ktlint)
}

ktlint {
    version.set(libs.versions.ktlint.get())
    filter {
        exclude { element ->
            element.file.invariantSeparatorsPath.contains("/build/generated/")
        }
    }
}

repositories {
    mavenCentral()
    google()
    maven("https://repo.styx.moe/releases")
    maven("https://repo.styx.moe/snapshots")
    mavenLocal()
}

apply(from = rootProject.file("gradle/mpv-build.gradle.kts"))
val mpvAarDependency: String by extra
val mpvLibcxxDir: File by extra

version = "0.3.0-rc4"

val appVersionCode = 20
val iosMarketingVersion = project.version.toString().substringBefore('-')

val dotEnv by lazy {
    DotEnvBuilder.dotEnv { addFileIfExists(rootProject.file(".env")) }
}

fun envConfig(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }
    ?: dotEnv[name]?.takeIf { it.isNotBlank() }

fun requiredEnvConfig(name: String) = providers.provider {
    envConfig(name)
        ?: error("Missing $name. Set it as an environment variable or in the root .env file.")
}

kotlin {
    jvmToolchain(21)
    androidTarget {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach {
        it.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            binaryOption("bundleId", "moe.styx.styx2m.ComposeApp")
        }
    }

    sourceSets {
        all {
            languageSettings {
                optIn("org.jetbrains.compose.resources.ExperimentalResourceApi")
            }
        }
        commonMain.dependencies {
            implementation(libs.compose.runtime)
            implementation(libs.compose.material3)
            implementation(libs.compose.material.icons.extended)
            implementation(libs.compose.components.resources)
            implementation(libs.styx.common.compose)
        }

        androidMain.dependencies {
            implementation(libs.androidx.appcompat)
            implementation(libs.androidx.activityCompose)
            implementation(libs.compose.uitooling)
            implementation(libs.kotlinx.coroutines.android)
            implementation(mpvAarDependency)
            implementation(libs.androidx.media3.exoplayer)
            implementation(libs.androidx.media3.ui)
            implementation(libs.jellyfin.media3.ffmpeg.decoder)
            implementation(libs.android.libass.media)
        }

        iosMain.dependencies {
            // Match styx-common's JSON version for KStore's Kotlin/Native I/O adapter.
            implementation(libs.kotlinx.serialization.json.io)
        }
    }
}

val isDevBuild = envConfig("STYX_DEV") == "true"
val resolvedAppName = if (isDevBuild) "Styx2m-Dev" else "Styx2m"

android {
    namespace = "moe.styx.styx2m"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 37

        applicationId = if (isDevBuild) "moe.styx.styx2m.dev" else "moe.styx.styx2m"
        versionCode = appVersionCode
        versionName = "${project.version}"
        base.archivesName = "$applicationId-v$versionName"

        manifestPlaceholders["appLabel"] = resolvedAppName
        manifestPlaceholders["appIcon"] = if (isDevBuild) "@mipmap/ic_launcher_dev" else "@mipmap/ic_launcher"
        manifestPlaceholders["appRoundIcon"] = if (isDevBuild) "@mipmap/ic_launcher_dev_round" else "@mipmap/ic_launcher_round"
        manifestPlaceholders["tvBanner"] = if (isDevBuild) "@drawable/tv_banner_dev" else "@drawable/tv_banner"
    }

    signingConfigs {
        create("release") {
            storeFile = envConfig("KEY_FILE_PATH").orEmpty()
                .let { if (it.isBlank()) file("../styx2m.jks") else File(it) }
            storePassword = envConfig("STYX_SIGNING_KEY_PASS")
            keyAlias = envConfig("STYX_SIGNING_ALIAS")
            keyPassword = envConfig("STYX_SIGNING_KEY_PASS")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            //noinspection ChromeOsAbiSupport - this should be covered by universal (?)
            include("arm64-v8a")
            isUniversalApk = true
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                project.file("../proguard.rules")
            )
        }
    }
    sourceSets["main"].apply {
        manifest.srcFile("src/androidMain/AndroidManifest.xml")
        res.srcDirs("src/androidMain/res")
        assets.srcDirs("src/androidMain/assets")
        resources.srcDirs("src/commonMain/resources")
        jniLibs.srcDir(mpvLibcxxDir)
    }

    packaging {
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

buildConfig {
    val siteURL = requiredEnvConfig("STYX_SITEURL")
    buildConfigField("DEBUG_TOKEN", envConfig("STYX_DEBUGTOKEN"))
    buildConfigField("APP_NAME", resolvedAppName)
    buildConfigField("APP_VERSION", provider { "${project.version}" })
    buildConfigField("APP_SECRET", requiredEnvConfig("STYX_SECRET"))
    buildConfigField("BASE_URL", requiredEnvConfig("STYX_BASEURL")) // Example: https://api.company.com
    buildConfigField("SITE_URL", siteURL) // Example: https://company.com
    buildConfigField("IMAGE_URL", requiredEnvConfig("STYX_IMAGEURL")) // Example: https://images.company.com
    buildConfigField("SITE", siteURL.map { it.removePrefix("https://").removePrefix("http://").trimEnd('/') })
    buildConfigField("BUILD_TIME", (System.currentTimeMillis() / 1000))
    buildConfigField("VERSION_CHECK_URL", "https://api.github.com/repos/Vodes/Styx-2m/tags")
}

tasks.register("printIosBundleVersion") {
    group = "versioning"
    description = "Prints iOS bundle version settings derived from the Gradle project version."
    notCompatibleWithConfigurationCache("This print-only helper is consumed by Xcode build scripts.")

    doLast {
        println("MARKETING_VERSION=$iosMarketingVersion")
        println("CURRENT_PROJECT_VERSION=$appVersionCode")
    }
}
