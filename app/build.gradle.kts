import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Assinatura de release: SÓ por variáveis de ambiente (GitHub Secrets) ou keystore.properties (fora do Git).
// Sem as quatro credenciais, qualquer tarefa de release falha com uma mensagem clara: não existe mais chave
// de desenvolvimento no repositório nem release assinado com ela. O debug usa a chave de debug padrão do Android
// (~/.android/debug.keystore), gerada em cada máquina.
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
        versionCode = 55
        versionName = "0.23.0"
    }

    signingConfigs {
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
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = false
            signingConfig = if (hasRelease) signingConfigs.getByName("release") else null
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

// Release sem credenciais: falha cedo, antes de compilar, em vez de gerar um APK sem assinatura ou com chave errada.
gradle.taskGraph.whenReady {
    val wantsRelease = allTasks.any { t -> t.project == project && (t.name.contains("Release") && (t.name.startsWith("assemble") || t.name.startsWith("bundle") || t.name.startsWith("package"))) }
    if (wantsRelease && !hasRelease) throw GradleException(
        "Release sem credenciais de assinatura. Defina ESQUEMAON_STORE_FILE, ESQUEMAON_STORE_PASSWORD, " +
            "ESQUEMAON_KEY_ALIAS e ESQUEMAON_KEY_PASSWORD (ou keystore.properties fora do Git)."
    )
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
    // Estado reativo para as telas (ViewModel + StateFlow coletado pelo Compose)
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    // QR Code: geração (core) + leitura pela câmera (embedded)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
