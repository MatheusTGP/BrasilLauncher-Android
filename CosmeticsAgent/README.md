# BrasilCosmetics (agente Java)

Desenha cosméticos (chapéus e pets) no jogador **sem modloader**. O launcher passa
`-javaagent:BrasilCosmetics.jar=<cosmetics.properties>` (veja `cosmetics/Cosmetics.kt` no app).

- **Versões:** 1.20.1 (vanilla/OptiFine, Forge/NeoForge e Fabric/Quilt, cada um com seus nomes) e 26.x (sem ofuscação).
- **Como funciona:** ao carregar `LivingEntityRenderer`, o agente insere antes do último `popPose()` uma chamada a um
  `Consumer` guardado em `System.getProperties()`. O resto é reflexão com os nomes do namespace em uso.
- **Modelos:** `src/main/resources/modelos/*.bbmodel` (Blockbench, "Generic Model"). Frente = north (-Z), direita = +X,
  pixels. Chapéu: origem no topo da cabeça. Pet: grupos `asa_direita`, `asa_esquerda`, `cauda`, `cabeca` são animados.
  Um `.bbmodel` com o mesmo id em `<pasta do jogo>/cosmetics/` substitui o do jar.
- **Ferramentas:** `tools/gerar_modelos.py` (modelos e miniaturas do launcher), `tools/gerar_nomes.py` (tabelas de nomes da 1.20.1).

Gerar o jar e copiar para os componentes do launcher:

```
./gradlew -p CosmeticsAgent agentJar
```

Depois de trocar o jar, atualize a data em `BrasilLauncher/src/main/assets/components/components/version` para o app
extrair de novo.
