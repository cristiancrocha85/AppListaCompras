plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.gms.google-services")
}

// Firebase: cada ambiente usa o seu projeto, com o seu arquivo:
//   app/src/oficial/google-services.json   (projeto oficial)
//   app/src/beta/google-services.json      (projeto de teste)

// O GitHub Actions passa a versão pela tag: -PversionName=X.Y.Z -PversionCode=N
//   android-vX.Y.Z        -> gradle assembleOficialRelease
//   android-teste-vX.Y.Z  -> gradle assembleBetaRelease (o app de TESTE)
val vName = (project.findProperty("versionName") as String?) ?: "1.0.0"
val vCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1

android {
    namespace = "br.listacompras.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "br.listacompras.app"
        minSdk = 26
        targetSdk = 34
        versionCode = vCode
        versionName = vName
    }

    // Dois apps separados, que podem ficar instalados juntos no mesmo celular.
    // Cada um usa o próprio projeto no Firebase e tem as próprias atualizações.
    flavorDimensions += "ambiente"
    productFlavors {
        create("oficial") {
            dimension = "ambiente"
            resValue("string", "app_name", "Lista de Compras")
            buildConfigField("String", "AMBIENTE", "\"oficial\"")
            buildConfigField("String", "TAG_PREFIXO", "\"android-v\"")
            buildConfigField("String", "ESQUEMA", "\"listacompras\"")
            manifestPlaceholders["esquema"] = "listacompras"
        }
        // O app de TESTE. O Android não aceita variante com nome começando com "test", por isso "beta".
        create("beta") {
            dimension = "ambiente"
            applicationIdSuffix = ".teste"
            resValue("string", "app_name", "Lista TESTE")
            buildConfigField("String", "AMBIENTE", "\"teste\"")
            buildConfigField("String", "TAG_PREFIXO", "\"android-teste-v\"")
            buildConfigField("String", "ESQUEMA", "\"listacompras-teste\"")
            manifestPlaceholders["esquema"] = "listacompras-teste"
        }
    }

    signingConfigs {
        // Chave de assinatura fixa (vem dos Secrets do GitHub). Precisa ser SEMPRE a mesma,
        // senão o Android não aceita instalar a atualização por cima.
        create("release") {
            val arq = System.getenv("KEYSTORE_FILE")
            if (arq != null) {
                storeFile = file(arq)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (System.getenv("KEYSTORE_FILE") != null)
                signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.google.zxing:core:3.5.3")   // QR Code do "Indicar o app"
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")

    // Firebase: login (sem cadastro ou com a conta Google) e banco Firestore
    implementation(platform("com.google.firebase:firebase-bom:33.5.1"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    // Entrar com a conta Google (Credential Manager)
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
}
