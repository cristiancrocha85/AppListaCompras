plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// O GitHub Actions passa a versão pela tag: -PversionName=X.Y.Z -PversionCode=N
//   android-vX.Y.Z        -> gradle assembleOficialRelease
//   android-teste-vX.Y.Z  -> gradle assembleTesteRelease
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
    // Cada um tem o próprio banco, o próprio login, a própria pasta no OneDrive
    // e as próprias atualizações.
    flavorDimensions += "ambiente"
    productFlavors {
        create("oficial") {
            dimension = "ambiente"
            resValue("string", "app_name", "Lista de Compras")
            buildConfigField("String", "AMBIENTE", "\"oficial\"")
            buildConfigField("String", "PASTA_PADRAO", "\"ListaCompras\"")
            buildConfigField("String", "TAG_PREFIXO", "\"android-v\"")
        }
        create("teste") {
            dimension = "ambiente"
            applicationIdSuffix = ".teste"
            resValue("string", "app_name", "Lista TESTE")
            buildConfigField("String", "AMBIENTE", "\"teste\"")
            buildConfigField("String", "PASTA_PADRAO", "\"ListaCompras-Teste\"")
            buildConfigField("String", "TAG_PREFIXO", "\"android-teste-v\"")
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
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
