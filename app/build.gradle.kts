import java.time.Duration
import java.util.Properties

/** Commits antes do primeiro versionado: o commit 87 do histórico vira a versão 0.1. */
val VERSION_BASE_COMMITS = 86

/**
 * Folga somada só ao `versionCode` (nunca ao `versionName`, que continua "0.<commits>"): em 17/11/2026 um APK de
 * teste veio de um branch temporário (`tmp/apk-combinado12`, commit 2b9b70c, mesclava várias branches de feature
 * ainda não voltadas ao `main`) com `versionCode` 637, maior que o do `main` daquele dia (616) — o Android recusa
 * atualizar para um `versionCode` menor, e desinstalar para forçar apagaria as moedas/progresso dos testadores.
 * Esta folga garante que o próximo APK do `main` sempre fique acima de qualquer build de teste já distribuído,
 * sem precisar reinstalar. Só suba este número se acontecer de novo (nunca baixe).
 *
 * 18/11/2026: aconteceu de novo — o APK instalado (`e57e299`, branch `feature/amigos-presenca`, 743 commits)
 * tinha `versionCode` maior que um branch novo criado a partir do `main` (728 commits, bem antes dos commits de
 * amigos/presença). Subiu de 100 para 200 pelo mesmo motivo de antes.
 */
val VERSION_CODE_SAFETY_OFFSET = 200

/**
 * Avisos no celular (§18.13): os dados do Firebase para [packageName], lidos de `app/google-services.json` (fora do git). Sem o
 * arquivo, vazios: o app funciona igual e a opção de avisos não aparece.
 */
fun firebaseFields(packageName: String): Map<String, String> {
    val names = listOf("FIREBASE_PROJECT", "FIREBASE_SENDER", "FIREBASE_APP", "FIREBASE_KEY")
    val file = file("google-services.json").takeIf { it.exists() } ?: return names.associateWith { "" }
    val root = groovy.json.JsonSlurper().parse(file) as Map<*, *>
    val project = root["project_info"] as Map<*, *>
    val client = (root["client"] as List<*>).map { it as Map<*, *> }.firstOrNull {
        ((it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"] == packageName
    } ?: return names.associateWith { "" }
    val key = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"]
    return names.zip(listOf(project["project_id"], project["project_number"], (client["client_info"] as Map<*, *>)["mobilesdk_app_id"], key).map { "$it" }).toMap()
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Rotas tipadas do navigation-compose.
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.gtranca"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        // Identificador na loja (definitivo depois de publicado; trocado de mestredacanastra em out/2026, antes da 1ª publicação). O código continua no pacote com.gtranca.
        applicationId = "br.com.funnyandplay.trancabot"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Versão 0.N até a primeira publicação: N sobe a cada commit (contagem do git a partir do commit 87 = 0.1).
        // Gere o APK depois de commitar para que a versão bata com o hash no nome do arquivo.
        val build = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
            .standardOutput.asText.map { it.trim().toInt() - VERSION_BASE_COMMITS }.getOrElse(1).coerceAtLeast(1)
        versionCode = build + VERSION_CODE_SAFETY_OFFSET
        versionName = "0.$build"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // §18.2: chave do aplicativo para o jogo online, lida de local.properties (fora do git). Vazia = sem assinatura.
        val onlineAppKey = rootProject.file("local.properties").takeIf { it.exists() }
            ?.let { f -> Properties().apply { f.inputStream().use(::load) }.getProperty("online.appKey") }.orEmpty()
        buildConfigField("String", "ONLINE_APP_KEY", "\"${onlineAppKey.replace("\"", "")}\"")
        // Botão "Jogar online": chave para esconder o online num build sem mexer no código. Ligado em todos os
        // builds desde 20/12/2026 (o 1º lançamento sai com o online, com a ficha e a política cobrindo os dados do
        // servidor e o link "Excluir minha conta", docs/loja); de 19 a 20/12/2026 o `release` saía com ele desligado.
        buildConfigField("Boolean", "ONLINE_ENABLED", "true")
    }

    // Assinatura de release: lida de keystore.properties (fora do git). Sem o arquivo, o release sai assinado com a
    // chave de debug, só para testar no celular o build otimizado (R8); nunca publique esse.
    val keystoreProps = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
        Properties().apply { file.inputStream().use(::load) }
    }
    signingConfigs {
        if (keystoreProps != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Todo APK de teste é o "Tranca-Bot Dev" (31/12/2026): outro identificador, para instalar ao lado do app da Play
        // sem desinstalar nem perder dados. O nome está em src/debug/res/values/strings.xml; o release (.aab) não muda.
        debug {
            applicationIdSuffix = ".dev"
            firebaseFields("br.com.funnyandplay.trancabot.dev").forEach { (name, value) -> buildConfigField("String", name, "\"$value\"") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            firebaseFields("br.com.funnyandplay.trancabot").forEach { (name, value) -> buildConfigField("String", name, "\"$value\"") }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // O .aab traz bibliotecas nativas (.so) de dependências; isto embute a tabela de símbolos delas no
            // pacote, para o Play Console ler as falhas e ANRs nativos sem upload manual de símbolos.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Testes locais (JVM) com JUnit 5 + Kotest, como nos módulos puros.
    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
            // Um laço no relógio virtual não pode prender o Gradle para sempre.
            it.timeout.set(Duration.ofMinutes(30))
        }
    }
}

kotlin {
    jvmToolchain(libs.versions.jvmTarget.get().toInt())
}

dependencies {
    implementation(project(":core-engine"))
    implementation(project(":ai"))
    implementation(project(":data"))
    implementation(project(":net"))
    // Jogo online (docs/plano-online.md): cliente do lobby/partida e QR Code do convite (só gera; o app não lê QR).
    implementation(project(":online-client"))
    implementation(libs.zxing.core)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.play.services.nearby)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.firebase.messaging)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotest.assertions.core)
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotlinx.coroutines.test)
    // §3.6 (02/12/2026): servidor WebSocket de teste de verdade (Ktor), para exercitar o OnlineTableDriver/SnapshotPacer
    // de verdade (não um TableDriver simplificado) num teste de integração — mesma técnica do FakeMatchServer de
    // :online-client (não reaproveitável direto: o construtor de MatchSession é `internal` a esse módulo).
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.server.websockets)
    testImplementation(libs.ktor.client.websockets)
    testRuntimeOnly(libs.junit.platform.launcher)

    // Testes de UI Compose no emulador/dispositivo.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
