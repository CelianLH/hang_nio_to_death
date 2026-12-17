import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()

fun localPrivateProperty(name: String): String? {
    val file = rootProject.file("local.properties")
    if (!file.exists()) return null
    val props = Properties()
    file.inputStream().use { props.load(it) }
    return props.getProperty(name)?.takeIf { it.isNotBlank() }
}

fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val nioAppSecret = System.getenv("NIO_APP_SECRET")?.takeIf { it.isNotBlank() }
    ?: localPrivateProperty("NIO_APP_SECRET")
    ?: ""
val nioClientCertPassword = System.getenv("NIO_CLIENT_CERT_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: localPrivateProperty("NIO_CLIENT_CERT_PASSWORD")
    ?: ""
fun privateString(name: String): String =
    System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: localPrivateProperty(name)
        ?: ""

val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
    ?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "com.shuto.happyvalley.niopowerswapassist"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.shuto.happyvalley.niopowerswapassist"
        minSdk = 26
        targetSdk = 36
        versionCode = ciRunNumber?.let { 100 + it } ?: 20
        versionName = "2.0.0"
        buildConfigField("String", "NIO_APP_SECRET", buildConfigString(nioAppSecret))
        buildConfigField("String", "NIO_CLIENT_CERT_PASSWORD", buildConfigString(nioClientCertPassword))
        buildConfigField("String", "NIO_E2EE_IDENTITY_ID", buildConfigString(privateString("NIO_E2EE_IDENTITY_ID")))
        buildConfigField("String", "NIO_E2EE_IDENTITY_DIGEST", buildConfigString(privateString("NIO_E2EE_IDENTITY_DIGEST")))
        buildConfigField("String", "NIO_E2EE_IDENTITY_KEY", buildConfigString(privateString("NIO_E2EE_IDENTITY_KEY")))
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD") ?: ""
                keyAlias = System.getenv("RELEASE_KEY_ALIAS") ?: ""
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD") ?: ""
            }
        }
    }

    flavorDimensions += "mapEngine"
    productFlavors {
        create("foss") {
            dimension = "mapEngine"
            isDefault = true
            buildConfigField("String", "MAP_ENGINE", "\"foss\"")
            buildConfigField("String", "AMAP_API_KEY", "\"\"")
        }
        create("amap") {
            dimension = "mapEngine"
            val amapKey = (project.findProperty("AMAP_API_KEY") as? String)
                ?: System.getenv("AMAP_API_KEY")
                ?: ""
            val escapedKey = amapKey.replace("\\", "\\\\").replace("\"", "\\\"")
            buildConfigField("String", "MAP_ENGINE", "\"amap\"")
            buildConfigField("String", "AMAP_API_KEY", "\"$escapedKey\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        disable += setOf(
            "ObsoleteLintCustomCheck",
            "GradleDependency",
            "NewerVersionAvailable",
            "AndroidGradlePluginVersion"
        )
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val unityLibrary = file("../unity-model/Builds/AndroidLibrary/unityLibrary")
    if (unityLibrary.exists()) implementation(project(":unityLibrary")) else implementation(project(":unity-stub"))
    val composeBom = platform("androidx.compose:compose-bom:2025.11.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.79")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")

    implementation("androidx.datastore:datastore-preferences:1.1.7")

    // Unity AssetBundle decoding (Apache-2.0 unity-kt sources vendored under core/unitykt)
    implementation("at.yawk.lz4:lz4-java:1.11.3")
    implementation("org.tukaani:xz:1.10")


    // Remote exterior live view (official RTMP + encrypted FLV playback)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-datasource-rtmp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")

    "fossImplementation"("org.maplibre.gl:android-sdk:11.8.0")

    // Liquid Glass (Backdrop) — UI foundation
    implementation("io.github.kyant0:backdrop:1.0.0")
    implementation("io.github.kyant0:capsule:2.1.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
