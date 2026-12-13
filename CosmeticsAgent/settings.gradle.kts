// Build separada do app: o agente é um jar Java puro (roda dentro do jogo, não no Android).
// Gerar: ./gradlew -p CosmeticsAgent agentJar  (copia o jar para os componentes do launcher)
pluginManagement {
    repositories {
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "CosmeticsAgent"
