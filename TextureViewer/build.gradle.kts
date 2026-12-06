// TextureViewer: tudo para ver texturas e modelos de resource packs do Minecraft: Java Edition (ler o pack, listar texturas, resolver modelos e gerar malhas 3D para prévia).
//
// Biblioteca Kotlin/JVM pura, de propósito: não depende do Android, do BrasilLauncher nem de outro módulo. Serve a qualquer programa;
// quem usa fornece só a decodificação de PNG (interface ImageCodec) e desenha as malhas como quiser.
plugins {
    id("java-library")
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
}

java {
    // O app (D8) aceita bytecode Java 11; mantém a biblioteca compatível com o Android
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
