// RustEngineDemo: um aplicativo mínimo só para testar o motor próprio em Rust (RustEngine/engine) num aparelho ou emulador, sem instalar
// o launcher inteiro (centenas de MB). Ele abre o Minecraft 1.0 do motor com o jar e os sons que estiverem em
//   <pasta externa do app>/mcr/client.jar  e  <pasta externa do app>/mcr/assets/   (adb push), ou nos de uma versão instalada.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android") version "2.4.21"
}

android {
    namespace = "com.matheustgp.rustenginedemo"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.matheustgp.rustenginedemo"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    splits {
        val arch = System.getProperty("arch", "all")
        if (arch != "all") {
            abi {
                isEnable = true
                reset()
                include(arch.replace("arm64", "arm64-v8a"))
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
    }
}

dependencies {
    implementation(project(":RustEngine"))
}
