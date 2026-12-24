import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.gusdslara.wearphone"
    compileSdk = 35
    defaultConfig {
        // Mesmo applicationId do app do relógio: exigência do Wear Data Layer.
        applicationId = "com.gusdslara.wearphone"
        minSdk = 30
        // 33: permite acordar a tela com WakeLock(ACQUIRE_CAUSES_WAKEUP) sem permissão especial.
        targetSdk = 33
        // Sobrescrevíveis por -PversionCode/-PversionName (builds de teste); o padrão é a versão publicada.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 5
        versionName = (project.findProperty("versionName") as String?) ?: "3.0.0"
    }
    // Assinatura de release: keystore.properties na raiz (fora do git; aponta para ~/dev/keystores/wearphone).
    // Phone e wear usam a MESMA chave (exigência do Wear Data Layer); chave estável = a atualização automática
    // (apps.gustavolara.pro) aceita as próximas versões. Sem o arquivo, cai na chave debug.
    val keystoreFile = rootProject.file("keystore.properties")
    val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }
    signingConfigs {
        if (keystoreFile.exists()) create("release") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName(if (keystoreFile.exists()) "release" else "debug")
        }
    }
    lint { checkReleaseBuilds = false; abortOnError = false }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(project(":core"))
    // Atualização automática e avisos (apps.gustavolara.pro), módulo vendorizado de apps-hub.
    implementation(project(":gl-updater"))
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("com.composables:icons-lucide:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
}
