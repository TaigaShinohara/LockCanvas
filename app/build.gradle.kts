import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("androidx.baselineprofile")
}

val keyRoot = rootProject.projectDir
val keystoreFile = keyRoot.resolve(".local/LockCanvas.keystore")
val propsFile = keyRoot.resolve(".local/signing.properties")
if (!keystoreFile.isFile || !propsFile.isFile) {
    throw GradleException("Refusing to build: signing key not found. Restore it from 1Password.")
}
val signingProps = Properties().apply { propsFile.inputStream().use { load(it) } }
val expectedCertSha256 = "4ad067400e9af7292deaba21da9a25c2d22f8883556c13a507ef9d21ab033333"
val actualCertSha256 = KeyStore.getInstance("PKCS12").run {
    keystoreFile.inputStream().use { load(it, signingProps.getProperty("storePassword").toCharArray()) }
    val cert = getCertificate(signingProps.getProperty("keyAlias"))
        ?: throw GradleException("Refusing to build: signing key alias not found.")
    MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
}
if (actualCertSha256 != expectedCertSha256) {
    throw GradleException("Refusing to build: signing certificate is $actualCertSha256, expected $expectedCertSha256.")
}

android {
    signingConfigs {
        create("persistent") {
            storeFile = keystoreFile
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    namespace = "com.lockcanvas.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.lockcanvas.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.4.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Instrumentation restarts its target process. Never target the installed
    // wallpaper owner, whose engine must stay bound during editor tests.
    testBuildType = "uiTest"
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("persistent") }
        create("uiTest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".uitest"
            matchingFallbacks += "debug"
        }
        release {
            signingConfig = signingConfigs.getByName("persistent")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("device") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }

    // Public release has no notification listener or history tile.
    listOf("debug", "uiTest", "device").forEach {
        sourceSets.getByName(it).manifest.srcFile("src/recording/AndroidManifest.xml")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")
    // Installs the bundled Baseline Profile so startup code is compiled ahead of time.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    "baselineProfile"(project(":baselineprofile"))

    val composeBom = platform("androidx.compose:compose-bom:2025.02.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    add("uiTestImplementation", "androidx.compose.ui:ui-test-manifest")
}
