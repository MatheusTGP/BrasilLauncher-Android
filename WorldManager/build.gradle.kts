// WorldManager: tudo sobre mundos do Minecraft (ler level.dat, listar mundos, mais adiante regiões e mapa).
//
// Biblioteca Kotlin/JVM pura, de propósito: não depende do Android nem do BrasilLauncher. Assim o código de mundo fica
// separado do app, testa rápido no computador (JUnit) e a interface fica no app, que só consome esta API.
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
