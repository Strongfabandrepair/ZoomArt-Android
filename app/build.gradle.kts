import java.io.File
import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.isFile) {
        propsFile.inputStream().use { load(it) }
    }
}

fun signingValue(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStorePath = signingValue("storeFile", "ZOOMART_UPLOAD_STORE_FILE")
val releaseStorePassword = signingValue("storePassword", "ZOOMART_UPLOAD_STORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "ZOOMART_UPLOAD_KEY_ALIAS")
val releaseKeyPassword = signingValue("keyPassword", "ZOOMART_UPLOAD_KEY_PASSWORD")
val releaseStoreFile = releaseStorePath?.let { path ->
    val f = File(path)
    if (f.isAbsolute) f else rootProject.file(path)
}
val hasReleaseSigning = releaseStoreFile?.isFile == true &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null
val signDebugWithReleaseKey = findProperty("signDebugWithReleaseKey")
    ?.toString()
    ?.equals("true", ignoreCase = true) == true

android {
    namespace = "com.example.zoomart"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.zoomart"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.7.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        getByName("debug") {
            isPseudoLocalesEnabled = true
            if (signDebugWithReleaseKey && hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "1536m"
            }
        }
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        htmlReport = true
        xmlReport = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

gradle.taskGraph.whenReady {
    val requireSigning = findProperty("requireReleaseSigning")?.toString()?.equals("true", ignoreCase = true) == true
    val releaseTaskNames = setOf("assembleRelease", "bundleRelease", "packageRelease", "signReleaseBundle")
    val buildingRelease = allTasks.any { it.project == project && it.name in releaseTaskNames }
    if (requireSigning && buildingRelease && !hasReleaseSigning) {
        throw org.gradle.api.GradleException(
            "Release signing is required (-PrequireReleaseSigning=true), but no valid keystore was configured. " +
                "Provide keystore.properties (see keystore.properties.example) or set " +
                "ZOOMART_UPLOAD_STORE_FILE, ZOOMART_UPLOAD_STORE_PASSWORD, ZOOMART_UPLOAD_KEY_ALIAS, and ZOOMART_UPLOAD_KEY_PASSWORD."
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    // U-overhaul: spring-physics micro-animations (SpringAnimation/SpringForce)
    implementation("androidx.dynamicanimation:dynamicanimation-ktx:1.1.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Package the maintained guides (all locales) directly, so the offline reader cannot drift from docs.
val prepareUserGuide = tasks.register<Sync>("prepareUserGuide") {
    from(rootProject.file("docs")) {
        include("USER_GUIDE*.md")
    }
    into(layout.buildDirectory.dir("generated/userGuideAssets"))
}
android.sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/userGuideAssets"))
tasks.named("preBuild").configure { dependsOn(prepareUserGuide) }
