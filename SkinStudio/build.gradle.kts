// SkinStudio: tudo para criar e editar skins do Minecraft: Java Edition (64x64, camadas, ferramentas de pintura, desfazer e malha 3D do boneco).
//
// Biblioteca Kotlin/JVM pura, de propósito: não depende do Android, do BrasilLauncher nem de outro módulo. Serve a qualquer programa;
// quem usa fornece só a decodificação de PNG (interface ImageCodec) e desenha o boneco como quiser.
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
