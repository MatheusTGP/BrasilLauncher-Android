// MeshViewer: um visualizador 3D de malhas para Android (OpenGL ES 3), neutro de propósito.
//
// Só sabe desenhar malhas com textura, girar com o dedo, dar zoom e dizer em que ponto do modelo o toque caiu. Não sabe o que
// é resource pack, skin ou Minecraft: não depende do app nem de outro módulo, e por isso serve ao TextureViewer, ao SkinStudio
// ou a qualquer programa. Quem usa converte o que tem em GlMesh.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android") version "2.4.21"
}

android {
    namespace = "com.matheustgp.meshviewer"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    // O app tem tipos de build além de debug/release (proguard, proguardNoDebug). Uma biblioteca Android só casa com o tipo
    // do app se tiver o mesmo nome: sem isto o Gradle falha com "No matching variant of project :MeshViewer".
    buildTypes {
        create("proguard") { initWith(getByName("debug")); matchingFallbacks += listOf("release", "debug") }
        create("proguardNoDebug") { initWith(getByName("debug")); matchingFallbacks += listOf("release", "debug") }
    }

    compileOptions {
        // O app (Java 21) consome bytecode Java 11 sem problema
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}
