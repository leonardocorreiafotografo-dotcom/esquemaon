import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Assinatura de release: variáveis de ambiente (GitHub Secrets) ou keystore.properties (fora do Git).
// Sem nada disso, usa a chave de desenvolvimento do repositório para o build continuar funcionando.
val ksProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun cfg(env: String, key: String): String? =
    (System.getenv(env) ?: ksProps.getProperty(key))?.takeIf { it.isNotBlank() }
val relStoreFile = cfg("ESQUEMAON_STORE_FILE", "storeFile")
val relStorePass = cfg("ESQUEMAON_STORE_PASSWORD", "storePassword")
val relKeyAlias = cfg("ESQUEMAON_KEY_ALIAS", "keyAlias")
val relKeyPass = cfg("ESQUEMAON_KEY_PASSWORD", "keyPassword")
val hasRelease = relStoreFile != null && relStorePass != null && relKeyAlias != null && relKeyPass != null

android {
    namespace = "com.esquemaon"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.esquemaon"
        minSdk = 26          // Android 8.0
        targetSdk = 34
        versionCode = 47
        versionName = "0.19.2"
    }

    signingConfigs {
        create("dev") {
            storeFile = file("esquemaon.jks")
            storePassword = "esquemaon"
            keyAlias = "esquemaon"
            keyPassword = "esquemaon"
        }
        if (hasRelease) {
            create("release") {
                storeFile = file(relStoreFile!!)
                storePassword = relStorePass
                keyAlias = relKeyAlias
                keyPassword = relKeyPass
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("dev")
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName(if (hasRelease) "release" else "dev")
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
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
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/version-control-info.textproto",
                "META-INF/com/android/build/gradle/app-metadata.properties",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
            )
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")

    // QR Code: geração (core) + leitura pela câmera (embedded)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
