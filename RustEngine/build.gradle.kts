// RustEngine: o motor do Minecraft em Rust (Starling, baseado no Horizon) embutido no BrasilLauncher.
//
// Diferente do resto do launcher, este módulo NÃO usa JVM, LWJGL nem os renderizadores (GL4ES, Zink...). O jogo é uma biblioteca
// nativa (libhorizon_android.so, uma NativeActivity com wgpu/Vulkan) que roda num processo próprio (:rustengine). O módulo traz:
//   - src/main/java/io/github/juanluci/starling : as Activities e a ponte JNI do Starling (MIT). O pacote NÃO pode mudar, porque os
//     nomes das funções JNI da .so são Java_io_github_juanluci_starling_*;
//   - src/main/java/com/matheustgp/rustengine/RustEngine.kt : a API que o launcher usa (disponibilidade e launch);
//   - src/main/jniLibs/<abi>/ e src/main/assets/ : o que tools/sync_engine.py gera (a .so, os launchers de Java e o prepare-kit).
// Sem a .so, o módulo compila normalmente e RustEngine.isSupported() devolve false.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android") version "2.4.21"
}

android {
    // O namespace é o do Starling para o R gerado casar com as referências (R.string.diagnostics_*, R.color.starling_*).
    namespace = "io.github.juanluci.starling"
    compileSdk = 36

    defaultConfig {
        minSdk = 26 // AAudio (cpal), como no Starling
    }

    // O app tem tipos de build além de debug/release (proguard, proguardNoDebug); a biblioteca precisa dos mesmos nomes.
    buildTypes {
        create("proguard") { initWith(getByName("debug")); matchingFallbacks += listOf("release", "debug") }
        create("proguardNoDebug") { initWith(getByName("debug")); matchingFallbacks += listOf("release", "debug") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        jniLibs {
            // libstarling_java.so / libstarling_javac.so são executados a partir da pasta de bibliotecas do app (o Starling prepara
            // os arquivos do jogo rodando um Java no aparelho), então precisam ser extraídos na instalação.
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}
