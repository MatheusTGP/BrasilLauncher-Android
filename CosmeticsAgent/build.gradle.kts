// Agente Java dos cosméticos (chapéus e pets) que o launcher injeta no jogo com -javaagent.
// O ASM vai dentro do jar, renomeado (com.matheustgp.cosmetics.asm), para não brigar com o ASM do Forge/Fabric.
plugins {
    java
    id("com.gradleup.shadow") version "8.3.9"
}

java {
    // 1.20.1 roda em Java 17; a 26.x em Java 25
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
}

dependencies {
    implementation("org.ow2.asm:asm:9.9")
    implementation("org.ow2.asm:asm-tree:9.9")
}

tasks.shadowJar {
    archiveFileName.set("BrasilCosmetics.jar")
    relocate("org.objectweb.asm", "com.matheustgp.cosmetics.asm")
    exclude("module-info.class", "META-INF/versions/**", "META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA")
    manifest {
        attributes(
            "Premain-Class" to "com.matheustgp.cosmetics.Agent",
            "Agent-Class" to "com.matheustgp.cosmetics.Agent",
            "Can-Redefine-Classes" to "false",
            "Can-Retransform-Classes" to "false",
        )
    }
}

// Copia o jar para os componentes que o launcher extrai no primeiro uso
tasks.register<Copy>("agentJar") {
    dependsOn(tasks.shadowJar)
    from(tasks.shadowJar.flatMap { it.archiveFile })
    into(layout.projectDirectory.dir("../BrasilLauncher/src/main/assets/components/components"))
}
