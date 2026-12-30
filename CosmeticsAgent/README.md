# BrasilCosmetics (agente Java)

Desenha cosméticos (chapéu, rosto, costas, pulso e pet, um de cada) no jogador **sem modloader**. O launcher passa
`-javaagent:BrasilCosmetics.jar=<cosmetics.properties>` (veja `cosmetics/Cosmetics.kt` no app).

- **Versões:** 1.17 até 1.21.11 (vanilla/OptiFine, Forge/NeoForge e Fabric/Quilt, cada um com seus nomes; uma tabela por
  versão em `src/main/resources/nomes/`) e 26.x (sem ofuscação). Três formas de desenhar: `render(entidade, ...)` até
  1.21.1, `render(estado, ...)` de 1.21.2 a 1.21.8 e `submit(estado, ...)` da 1.21.9 em diante (veja `GameVersion`).
- **Como funciona:** ao carregar `LivingEntityRenderer`, o agente insere antes do último `popPose()` uma chamada a um
  `Consumer` guardado em `System.getProperties()`. O resto é reflexão com os nomes do namespace em uso.
- **Modelos:** `src/main/resources/modelos/*.bbmodel` (Blockbench, "Generic Model"). Frente = north (-Z), direita = +X,
  pixels. Chapéu e rosto: origem no topo da cabeça. Costas: origem no pescoço (grupos `asa_direita`/`asa_esquerda`
  batem devagar). Pulso: origem no ombro direito (o agente estreita para o braço fino). Pet: grupos `asa_direita`,
  `asa_esquerda`, `cauda`, `cabeca`, `ferrao` são animados. Chaves no `.properties`: `chapeu`, `rosto`, `costas`,
  `pulso`, `pet`.
  Um `.bbmodel` com o mesmo id em `<pasta do jogo>/cosmetics/` substitui o do jar.
- **Ferramentas:** `tools/gerar_modelos.py` (modelos e miniaturas do launcher), `tools/extrair_assinaturas.py` +
  `tools/gerar_nomes.py` (tabelas de nomes: o primeiro lê o `client.txt` oficial de cada versão, o segundo cruza com o
  intermediary do Fabric e o SRG do Forge e grava `nomes/<versão>.map`).

Gerar o jar e copiar para os componentes do launcher:

```
./gradlew -p CosmeticsAgent agentJar
```

Depois de trocar o jar, atualize a data em `BrasilLauncher/src/main/assets/components/components/version` para o app
extrair de novo.
