<div align="center">

<img width="150" src=".github/images/icon.svg" alt="Ícone do BrasilLauncher">

# BrasilLauncher

> [!WARNING]
> **⚠️ AVISO SOBRE ESTE FORK**
>
> Este repositório é um fork temporário do [BrasilLauncher original](https://github.com/MatheusTGP/BrasilLauncher-Android), projeto desenvolvido por Matheus. As modificações aqui são destinadas a corrigir problemas e implementar melhorias que ainda não estão disponíveis no projeto original. Quando essas correções e melhorias forem incorporadas ao repositório original, este fork poderá se tornar obsoleto e deixar de receber atualizações. Para obter a versão oficial e atualizada, acompanhe o [repositório original](https://github.com/MatheusTGP/BrasilLauncher-Android). O objetivo deste fork não é substituir permanentemente o projeto original.

### Minecraft: Java Edition no seu celular Android — simples, rápido e em português.

[![Licença: GPL v3](https://img.shields.io/badge/licen%C3%A7a-GPL%20v3-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Arquiteturas](https://img.shields.io/badge/ABIs-arm64%20%7C%20arm%20%7C%20x86__64%20%7C%20x86-informational)
![Idiomas](https://img.shields.io/badge/idiomas-9-orange)
![Minecraft](https://img.shields.io/badge/Minecraft-Alpha%20%E2%86%92%2026.4-62B47A)

**[Baixar](../../releases)** · **[Recursos](#-recursos)** · **[Capturas](#-capturas-de-tela)** · **[Checklist](#-checklist)** · **[Renderizadores](#-renderizadores)** · **[Compilar](#-compilar)** · **[Histórico](CHANGELOG.md)** · **[Documentação](documentation/PROJECT_STATUS.md)** · **[Perguntas frequentes](#-perguntas-frequentes)** · **[English](README.en.md)**

<br>

<img src="docs/screenshots/01-inicio.jpg" width="900" alt="Tela inicial do BrasilLauncher">

</div>

---

## ✨ O que é

O **BrasilLauncher** é um launcher de **Minecraft: Java Edition para Android**, feito por
[Matheus TGP](https://www.youtube.com/@matheustgamerproofc), com interface em português e foco em ser **fácil de usar** sem abrir mão
de recursos avançados. Ele roda de versões antigas (Alpha, Beta, 1.0) até as mais novas (**26.4** e os snapshots), com mods, modpacks, controles na
tela personalizáveis e vários renderizadores para você escolher o melhor para o seu aparelho.

> ⚠️ **Versão não oficial**, modificada a partir do [ZalithLauncher](https://github.com/ZalithLauncher/ZalithLauncher) (MovTery), que
> por sua vez nasceu do [PojavLauncher](https://github.com/PojavLauncherTeam/PojavLauncher). Não é afiliado à Mojang nem à Microsoft.
> Para jogar com conta Microsoft é preciso ter o **Minecraft: Java Edition**.

## 📥 Baixar e instalar

1. Abra a página de **[Releases](../../releases)** e baixe o APK da última versão.
2. Escolha o arquivo certo para o seu aparelho:

   | Arquivo | Para quem |
   |---|---|
   | `BrasilLauncher-x.y.z-arm64-v8a.apk` | **Quase todos os celulares atuais** (64 bits). Comece por este. |
   | `BrasilLauncher-x.y.z-armeabi-v7a.apk` | Celulares antigos de 32 bits |
   | `BrasilLauncher-x.y.z-x86_64.apk` / `-x86.apk` | Emuladores e alguns tablets |
   | `BrasilLauncher-x.y.z.apk` | Universal (todas as arquiteturas num arquivo só, é o maior) |

3. Instale o APK (o Android vai pedir para permitir a instalação de apps desta fonte).
4. Na primeira abertura o launcher descompacta os componentes (Java e bibliotecas). Leva um pouco, **só da primeira vez**.

Cada release traz um arquivo **`SHA256SUMS.txt`** para você conferir a integridade dos APKs.

**Requisitos:** Android 8.0 ou mais novo, **4 GB de RAM ou mais** recomendados (quanto mais, melhor) e espaço livre: o jogo e os JREs
ocupam alguns GB.

## 📸 Capturas de tela

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-inicio.jpg" width="440" alt="Início"></td>
    <td align="center"><img src="docs/screenshots/02-versoes.jpg" width="440" alt="Versões"></td>
  </tr>
  <tr>
    <td align="center"><b>Início</b><br>Saudação, conta ativa, renderizador, novidades e o botão Jogar.</td>
    <td align="center"><b>Versões</b><br>Download de versões oficiais, snapshots, beta, alpha, especiais e Rust.</td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/07-servidores.jpg" width="440" alt="Servidores"></td>
    <td align="center"><img src="docs/screenshots/11-jogo-toque-horizon.jpg" width="440" alt="Dentro do jogo"></td>
  </tr>
  <tr>
    <td align="center"><b>Servidores</b><br>Lista com busca, edição, ordenação e categorias (Pvp, Skyblock...).</td>
    <td align="center"><b>Dentro do jogo</b><br>Minecraft 1.20.1 com o Toque Horizon: joystick, ataque, pulo, agachar e correr.</td>
  </tr>
</table>

➡️ Mais capturas (Instâncias, Mods, Texturas, Skin Studio, Contas, Renderizador, Configurações e a primeira abertura) em **[docs/screenshots](docs/screenshots/README.md)**.

## 🎮 Recursos

**Versões e instâncias**
- Versões oficiais, snapshots, versões antigas e as **edições de brincadeira** da Mojang (Potato, Craftmine, Infinite...).
- **Forge, NeoForge (inclusive 26.x), Fabric, Quilt e OptiFine** instalados com um toque (se um loader falhar, ele aparece com um aviso e dá para tentar de novo), mais o **LabyMod** (experimental).
- Instâncias editáveis: ícone, nome, Java, argumentos, `options.txt`, servidores e mundos, com **isolamento** por instância.
- Atalho na tela inicial do Android para abrir uma instância direto, com o ícone dela.
- **Executar `.jar`**: rode instaladores (OptiFine, Forge, Fabric...) direto do celular.

**Mods, modpacks e conteúdo**
- Baixe **mods, texturas e shaders do Modrinth e do CurseForge** direto na instância, com resolução de dependências.
- Instale **modpacks** (Modrinth e CurseForge) ou importe `.mrpack` / `.zip`: o launcher cria a instância pronta.
- Lista de **servidores** com busca, filtros, ping e banner, e botão para enviar o servidor para a instância.
- **Jogar com amigos (LAN)** pelo mesmo Wi‑Fi ou à distância (por código), sem abrir portas.

**Contas e skins**
- Conta **offline** (com skin própria, inclusive em LAN), conta **Microsoft** e **login por servidor de autenticação** (authlib-injector).
- **Galeria de capas e skins** para conta offline: a capa aparece no jogo, inclusive em LAN.
- **Skin Studio**: editor de skin com prévia 3D. Busca de skin de qualquer jogador pelo nome.
- Visualizador de **texturas** e ferramentas de mundo.

**Controles**
- **Toque Horizon** (padrão): controle por toque pensado para o Minecraft, com joystick que não "treme" e botões de ação no lugar certo.
- Controles na tela com vários layouts, **editor completo** (edição múltipla, desfazer/refazer, alinhar e distribuir), estilo de botão
  **Bedrock**, teclado, joystick virtual, **touchpad** com gestos e cursor do mouse personalizável.
- Suporte a **controle (gamepad)**, ao **giroscópio** (com sensibilidade, suavização e inversão de eixos) e a mouse e teclado físicos.

**Desempenho**
- **Escolha automática do renderizador** de acordo com a versão do Minecraft.
- **Modo economia** (menos calor e bateria), **resolução personalizada**, limite de FPS e perfis **Baixa / Média / Alta** com ajustes do OptiFine.
- Coletor de lixo do Java ajustado para menos travadas e **conferência rápida de arquivos** (não relê o jogo inteiro a cada abertura).

**Visual e idiomas**
- Abertura (splash) e tela de instalação nova, no estilo do jogo, e avisos de "nada por aqui" com desenhos em pixel nas telas vazias.
- Tema **Clássico** (Minecraft) como padrão, 13 cores de tema, modo claro, escuro e **preto AMOLED**, fundos da tela inicial à escolha e a opção de usar a **fonte estilo Minecraft** em todo o app.
- Traduzido para **português**, inglês, árabe, alemão, francês, russo, vietnamita e chinês (simplificado e tradicional).

## 🖼️ Renderizadores

O renderizador é o "tradutor" entre o OpenGL do Minecraft e a GPU do celular. A tela **Renderizador** do launcher explica cada um em
linguagem simples e mostra para quais versões ele serve. Na dúvida, deixe em **Auto**.

| Renderizador | Versões do Minecraft | Para quê |
|---|---|---|
| **Auto** | escolhido por versão | Recomendado: Krypton até a 1.12.2 e MobileGlues da 1.13 em diante |
| **Krypton** (NG-GL4ES) | todas | Coringa: boa compatibilidade na maioria dos aparelhos |
| **MobileGlues** | 1.17 ou mais nova | OpenGL 4.0; necessário no 26.2+ e bom para shaders |
| **GL4ES** | até a 1.16 | Aparelhos fracos e versões antigas |
| **LTW** | 1.17 ou mais nova | Tradutor fino, leve e rápido (experimental) |
| **VulkanZink / Kopper Zink** | todas | Via Vulkan (Mesa 25 e Mesa 26.3), em aparelhos com bom driver. O limite de 60 FPS some com o VSync desligado no jogo |
| **VirGL** | todas | Caminho alternativo |

## ✅ Checklist

**Já funciona**
- [x] Versões oficiais, **snapshots**, beta e alpha, até a **26.4**
- [x] **Modpacks** do Modrinth e do CurseForge (instalação e importação de `.mrpack` / `.zip`)
- [x] Forge, NeoForge (26.x), Fabric, Quilt e OptiFine
- [x] Mods, texturas e shaders do Modrinth e do CurseForge
- [x] Contas offline, Microsoft e authlib-injector; skins e **capas** para conta offline
- [x] Toque Horizon, controles personalizáveis, gamepad e giroscópio
- [x] Renderizador automático (Krypton até a 1.12.2, MobileGlues da 1.13 em diante)
- [x] Servidores com busca e filtros por categoria
- [x] Jogar com amigos (LAN) e 9 idiomas

**Em andamento / a fazer**
- [x] Workflows de build e publicação: APKs de debug para todas as arquiteturas; Releases de versão por tag `v*`
- [ ] Validar em dispositivos reais as arquiteturas e combinações de instaladores que ainda não têm registro reproduzível
- [ ] Mostrar o nome ao lado dos ícones dos loaders na instalação de mods
- [ ] Traduzir as telas novas para todos os idiomas (hoje só português e inglês)
- [ ] LabyMod (experimental) estável em versões antigas
- [ ] Motor "Minecraft em Rust" (experimental)

O workflow **Debug APK** também publica o APK ARM64 numa Release de teste. A compilação e a publicação não significam que todas
as arquiteturas foram instaladas ou testadas em dispositivos. Consulte o [histórico](CHANGELOG.md), a
[arquitetura](documentation/ARCHITECTURE.md) e o [status e limitações](documentation/PROJECT_STATUS.md).

O usuário também relatou testes manuais bem-sucedidos no Motorola moto g34 5G com Forge `1.12.2-14.23.5.2864` sozinho e
com Forge + OptiFine. Esses resultados não são testes automatizados e não validam outras arquiteturas.

## 🧩 Compilar

**Você vai precisar de:** Android Studio (ou só o Gradle), **JDK 21**, Android SDK 36 e **NDK 27.3.13750724**.

```bash
# 1) Os jars do LWJGL que o app embute (gerados a partir de jre_lwjgl3glfw/)
./gradlew :jre_lwjgl3glfw:lwjgl-3.3.3:jar :jre_lwjgl3glfw:lwjgl-3.4.1:jar

# 2) APK de debug
./gradlew :BrasilLauncher:assembleDebug
```

> Use o **JDK 21**: o JDK 25 não funciona com a versão do Gradle do projeto.

**Assinatura do release.** Sem configuração, o APK de release sai assinado com a chave de debug (roda, mas não é o oficial). Para
assinar com a sua chave, crie `keystore.properties` na raiz (já está no `.gitignore`):

```properties
storeFile=meu-release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

**CurseForge.** A busca de mods do CurseForge precisa de uma chave de API: ponha em `curseforge_key.txt` na raiz (no `.gitignore`)
ou na variável de ambiente `CURSEFORGE_API_KEY`. Sem a chave, o resto funciona e a busca do CurseForge fica desligada.

**O jogo em Rust.** O módulo `RustEngine` (motor experimental, "Minecraft em Rust") gera seus binários com `RustEngine/tools/sync_engine.py`
e eles não entram no repositório.

### Estrutura do projeto

| Pasta | O que é |
|---|---|
| `BrasilLauncher/` | O aplicativo: telas, contas, instâncias, motor do jogo (JVM, entrada, renderizadores) e código nativo em C (`src/main/jni`) |
| `jre_lwjgl3glfw/` | Camada GLFW/LWJGL para o Android (gera os jars `merged-modules`) |
| `SkinStudio/`, `TextureViewer/`, `MeshViewer/`, `WorldManager/` | Módulos de skins, texturas, malhas 3D e mundos |
| `RustEngine/`, `RustEngineDemo/` | Motor experimental em Rust e o app de demonstração |

## ❓ Perguntas frequentes

**Preciso comprar o Minecraft?** Para jogar online e com conta Microsoft, sim. Com conta offline dá para jogar em modo local e em
servidores que aceitam.

**O jogo trava ou fica lento. O que faço?** Experimente, nesta ordem: (1) o renderizador **Auto**; (2) o **Modo economia** em
Configurações; (3) menos distância de renderização; (4) o perfil **Baixa** na aba Desempenho da instância. Se ainda assim travar,
abra uma [issue](../../issues) com o `latestlog.txt`.

**Qual renderizador é o melhor?** Depende do aparelho e da versão. O **Auto** já escolhe um bom padrão; a tela Renderizador explica
as alternativas.

**Funciona no emulador?** O launcher abre, mas o MobileGlues não roda em emulador (use Krypton ou GL4ES).

**Onde ficam os arquivos do jogo?** Na pasta do jogo (`.minecraft`) dentro dos dados do app; dá para trocar em Configurações.

**Dá para usar o LabyMod?** Existe uma instalação **experimental** do LabyMod 4 (build 4.0.2) para algumas versões. Ela baixa tudo dos
servidores do LabyMod e ainda pode falhar em versões antigas.

## 🤝 Contribuir

Ideias, relatos de bug e traduções são muito bem-vindos. Abra uma [issue](../../issues/new/choose) (há modelos para bug e sugestão)
ou um *pull request*. As traduções ficam em `BrasilLauncher/src/main/res/values-*/strings.xml`.

## 💚 Apoie o projeto

Gostou? Veja o canal no [YouTube](https://www.youtube.com/@matheustgamerproofc) e apoie o projeto em
[buymeacoffee.com/matheustgp](https://buymeacoffee.com/matheustgp).

## 📜 Licença e créditos

O BrasilLauncher é software livre sob a **GNU GPL v3** (veja [`LICENSE`](LICENSE)). Ele é construído sobre o trabalho de muitos
projetos de código aberto: **ZalithLauncher** e **ZalithLauncher 2** (MovTery), **PojavLauncher**, **Amethyst**, **MobileGlues**,
**LTW**, **NG-GL4ES**, **SimpleFPEWrapper**, **GL4ES**, **Mesa**, **ANGLE**, **LWJGL**, **SDL**, **OpenAL Soft**, **OpenJDK**,
**Monocraft** (fonte), **authlib-injector**, **Terracotta/EasyTier** e muitos outros.

➡️ A lista completa, com licença e link do código-fonte de cada um, está em **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)** e na
tela **Sobre** do aplicativo.

> **Minecraft** é marca registrada da Mojang Synergies AB. O BrasilLauncher não é afiliado, aprovado nem endossado pela Mojang ou pela
> Microsoft e **não distribui o jogo**: os arquivos do Minecraft são baixados dos servidores oficiais da Mojang. **LabyMod** é marca da
> LabyMedia GmbH, que não tem relação com este projeto.
