plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.nexus.assistant"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.nexus.assistant"
        minSdk = 26
        targetSdk = 35
        // Incrémenté à chaque correctif livré : un APK de même version que
        // celle déjà installée est refusé par l'installateur MIUI (« app not
        // installed » alors que l'APK est valide).
        versionCode = 8
        versionName = "0.1.7"
        // Tests instrumentés : navigation et rendu Compose sur un appareil.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    // Icônes étendues : ondes, caméra, vision, web (écran vocal + navigation).
    implementation("androidx.compose.material:material-icons-extended")

    // Sérialisation JSON de la couche IA (léger, pas de client HTTP lourd).
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    // Lecture locale des QR codes et codes-barres : Java pur, hors ligne,
    // aucun service Google (le décodage ne quitte jamais le téléphone).
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.0.21")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    // Tests instrumentés (appareil réel ou émulateur) : ui-test-junit4 pour
    // Compose, runner AndroidX pour lancer l'APK de test.
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.06.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
