import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Yerel derlemeler için local.properties dosyasını oku (varsa)
val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        load(localPropertiesFile.inputStream())
    }
}

android {
    namespace = "com.sade.muzik"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.sade.muzik"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "1.11"
    }

    // Sadece Türkçe (tr) kaynaklarını APK içine dahil et, diğer dilleri çıkar
    androidResources {
        localeFilters += listOf("tr")
    }

    // Sadece modern 64-bit ARM mimarisini paketle (FFmpeg ve native kütüphane boyutunu ciddi oranda düşürür)
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    // Çıktı APK dosyasını sürüm numarasına göre isimlendir
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName =
                "SadeMuzik-v${defaultConfig.versionName}-${buildType.name}.apk"
        }
    }

    signingConfigs {
        create("release") {
            // Önce GitHub Actions ortam değişkenlerine (System.getenv), yoksa local.properties'e bakar
            val keystorePath = System.getenv("SIGNING_KEYSTORE_PATH")
                ?: localProperties.getProperty("SIGNING_KEYSTORE_PATH")
                ?: "release.jks"
            
            val keystoreFile = file(keystorePath)
            if (keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                    ?: localProperties.getProperty("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                    ?: localProperties.getProperty("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                    ?: localProperties.getProperty("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Eğer release keystore tanımlıysa onunla, değilse hata vermemesi için debug ile imzalar
            val releaseSigning = signingConfigs.getByName("release")
            signingConfig = if (releaseSigning.storeFile?.exists() == true) {
                releaseSigning
            } else {
                signingConfigs.getByName("debug")
            }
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

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Eski derleme çıktılarını ve APK önbelleğini temizleyen görev
tasks.register<Delete>("cleanApkCache") {
    delete(layout.buildDirectory.dir("outputs/apk"))
    delete(layout.buildDirectory.dir("intermediates"))
}

// Her release derlemesinden önce eski APK önbelleğini temizle
tasks.matching { it.name == "assembleRelease" }.configureEach {
    dependsOn("cleanApkCache")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    implementation(libs.media3.ffmpeg.decoder)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)
    implementation(libs.palette.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.guava)
    implementation(libs.guava)
}
