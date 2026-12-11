# Avisos de terceiros / Third-party notices

O **BrasilLauncher** é software livre sob a **GNU GPL v3** (veja [`LICENSE`](LICENSE)), copyright © 2026 MatheusTGP nos arquivos próprios.
Ele é uma **versão não oficial, modificada a partir do [ZalithLauncher](https://github.com/ZalithLauncher/ZalithLauncher) (MovTery)**
e usa, em forma de código ou de biblioteca, o trabalho de outros projetos. Esta página lista cada um, com a licença e onde achar o
código-fonte. A mesma lista aparece na tela **Sobre** do aplicativo.

*English: BrasilLauncher is free software under the GNU GPL v3. It is an unofficial, modified version of ZalithLauncher and bundles
the third-party projects listed below. Each entry shows its license and where to get the source code.*

---

## Condições que valem para todo o projeto

- **ZalithLauncher 2** (GPL-3.0 + termos adicionais do §7 da GPLv3) exige: nome diferente do original, aviso visível de "versão não
  oficial" e manutenção dos avisos de copyright. O BrasilLauncher tem outro nome, o aviso aparece na tela **Sobre** e os cabeçalhos de
  copyright dos arquivos de origem foram mantidos.
- **Código-fonte correspondente:** o código-fonte completo do BrasilLauncher está neste repositório. As bibliotecas nativas de
  terceiros (`.so`) vão no APK como arquivos separados e podem ser trocadas recompilando o APK com o projeto.
- **Bibliotecas LGPL** (MobileGlues, SimpleFPEWrapper, LTW, OpenAL Soft, PojavLauncher, Amethyst e outras): são usadas sem modificação de
  código, como bibliotecas separadas. O código-fonte delas está nos links abaixo; os textos das licenças em
  <https://www.gnu.org/licenses/lgpl-3.0.html> e <https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html>.

## Textos de licença incluídos no aplicativo

| Arquivo | Licença |
|---|---|
| [`LICENSE`](LICENSE) | GNU GPL v3 (BrasilLauncher) |
| [`BrasilLauncher/src/main/assets/licenses/Monocraft-OFL.txt`](BrasilLauncher/src/main/assets/licenses/Monocraft-OFL.txt) | SIL Open Font License 1.1 (fonte Monocraft) |
| `assets/licenses/mobileglues-lgplv2.1-license.txt` (dentro do `MobileGlues-release.aar`) | LGPL-2.1 (MobileGlues) |

---

## Base do projeto e referências

| Projeto | Licença | Código-fonte |
|---|---|---|
| ZalithLauncher (MovTery) | GPL-3.0 | <https://github.com/ZalithLauncher/ZalithLauncher> |
| ZalithLauncher 2 (MovTery) | GPL-3.0 + GPLv3 §7 | <https://github.com/ZalithLauncher/ZalithLauncher2> |
| PojavLauncher | LGPL-3.0 | <https://github.com/PojavLauncherTeam/PojavLauncher> |
| Amethyst-Android (AngelAuraMC) | LGPL-3.0 | <https://github.com/AngelAuraMC/Amethyst-Android> |
| HMCL (trechos de código) | GPL-3.0 | <https://github.com/HMCL-dev/HMCL> |
| Boardwalk (JVM Launcher) | Apache-2.0 / GPLv2 | <https://github.com/zhuowei/Boardwalk> |
| Terracotta + EasyTier (sala online) | AGPL-3.0 / LGPL-3.0 | <https://github.com/burningtnt/Terracotta> |

## Renderizadores e gráficos

| Projeto | Licença | Código-fonte |
|---|---|---|
| MobileGlues | LGPL-2.1 | <https://github.com/MobileGL-Dev/MobileGlues> |
| SimpleFPEWrapper | LGPL-3.0 | <https://github.com/MobileGL-Dev/SimpleFPEWrapper> |
| LTW (Large Thin Wrapper) | LGPL-3.0 | <https://github.com/MojoLauncher/LTW> |
| NG-GL4ES (Krypton Wrapper) | MIT | <https://github.com/BZLZHH/NG-GL4ES> |
| GL4ES | MIT | <https://github.com/ptitSeb/gl4es> |
| Mesa 3D (OSMesa, Zink, Kopper, Turnip), virglrenderer, libepoxy. Zink 25.0.7 e Turnip 26.3.1 compilados do código oficial: veja `BrasilLauncher/tools/mesa` | MIT | <https://docs.mesa3d.org/license.html> |
| PanVK para Mali (`libvulkan_panfrost.so`, Mesa 26.3.0-devel, release panvk-kbase-v26.3.1, sha256 `62c2b3f9...3c5348`). Usa os cabeçalhos UAPI do mali_kbase (GPL-2.0 WITH Linux-syscall-note) | MIT (Mesa) | <https://github.com/zenithblue-oss/panvk-kbase-android> |
| ANGLE | BSD-3-Clause | <https://github.com/google/angle> |
| SPIRV-Cross, glslang, shaderc | Apache-2.0 / BSD-3-Clause | <https://github.com/KhronosGroup/SPIRV-Cross> |
| GLFW | zlib | <https://github.com/glfw/glfw> |
| FreeType | FreeType License / GPLv2 | <https://freetype.org/license.html> |
| LWJGL 3 | BSD-3-Clause | <https://github.com/LWJGL/lwjgl3> |

## Fonte, Java, entrada e áudio

| Projeto | Licença | Código-fonte |
|---|---|---|
| **Monocraft** (Idrees Hassan), fonte estilo Minecraft | **OFL-1.1** | <https://github.com/IdreesInc/Monocraft> |
| OpenJDK 8, 17, 21 e 25 (compilações do ZalithLauncher 2 embutidas no APK) | GPLv2 + Classpath Exception | <https://openjdk.org> · <https://github.com/ZalithLauncher/ZalithLauncher2> |
| Caciocavallo (AWT no Android) | GPL-2.0 | <https://github.com/PojavLauncherTeam/caciocavallo> |
| SDL3 / sdl2-compat | zlib | <https://github.com/libsdl-org/SDL> |
| OpenAL Soft | LGPL-2.0 | <https://github.com/kcat/openal-soft> |
| Oboe (Google) | Apache-2.0 | <https://github.com/google/oboe> |
| TouchController | LGPL-3.0 | <https://github.com/TouchController/TouchController> |
| android_gamepad_remapper | LGPL-3.0 | <https://github.com/Mathias-Boulay/android_gamepad_remapper> |
| virtual-joystick-android | Apache-2.0 | <https://github.com/Mathias-Boulay/virtual-joystick-android> |
| pro-grade (Java Sandbox) | Apache-2.0 | <https://github.com/pro-grade/pro-grade> |
| bhook / bytehook (ByteDance) | MIT | <https://github.com/bytedance/bhook> |

> A **Monocraft** é uma fonte *inspirada* no estilo do Minecraft; não é a fonte oficial do jogo. A OFL-1.1 permite usar, estudar,
> copiar e redistribuir a fonte, desde que o aviso de copyright e a licença acompanhem (veja o arquivo acima).

## Contas e skins

| Projeto | Licença | Código-fonte |
|---|---|---|
| authlib-injector (usado sem modificações, como agente Java) | AGPL-3.0+ (com exceção para launchers) | <https://github.com/yushijinhun/authlib-injector> |

## Bibliotecas Java e Android

OkHttp, Gson, Glide, Material Components, Flexbox, Apache Commons Codec, exp4j, EventBus, StringFog, PowerSpinner,
checkerboarddrawable (Apache-2.0 ou similar) · FloatingX, DslTablayout, ExtendedView, portrait-sdp / portrait-ssp, toml4j,
AndroidViewAnimations (MIT) · CommonMark, HtmlCleaner (BSD-3-Clause) · XZ for Java (0BSD) · JNA (LGPL-2.1 / Apache-2.0).
As licenças de cada uma estão na tela **Sobre**.

---

## Toque Horizon (controles de toque)

O controle "Toque Horizon" (`com.matheustgp.brasillauncher.horizontouch`) é uma recriação em Kotlin dos controles de toque do
**Starling/Horizon** (https://github.com/starling-client/starling), licença **MIT**, Copyright (c) 2026 Ludovic Marie and the
Horizon contributors. As posições e opções padrão vêm do `touch/layout.rs` deles, e os sprites dos botões em
`assets/horizon_touch/` são os do Starling, desenhados do zero (não são texturas da Mojang). O texto da licença acompanha os
sprites em `assets/horizon_touch/STARLING_LICENSE_MIT.txt`.

## Marcas e serviços de terceiros

- **Minecraft** é marca registrada da **Mojang Synergies AB**. O BrasilLauncher **não é afiliado, aprovado nem endossado pela Mojang
  ou pela Microsoft** e **não distribui o jogo**: os arquivos do Minecraft são baixados dos servidores oficiais da Mojang. Para jogar
  com conta Microsoft, é preciso ter o Minecraft: Java Edition. O login Microsoft usa o identificador público do launcher oficial.
- **LabyMod** é produto e marca da **LabyMedia GmbH**. A instalação do LabyMod no BrasilLauncher é **experimental**: nenhum arquivo do
  LabyMod faz parte deste repositório nem do APK; o launcher baixa tudo dos servidores públicos do LabyMod, no aparelho do usuário,
  que continua sujeito aos termos de uso do LabyMod. O logo aparece só para identificar o cliente na lista de instalação.
- **LittleSkin** (littleskin.cn) é um serviço público de skins e capas. O BrasilLauncher só lista e baixa, no aparelho do usuário, o que
  o jogador escolhe na galeria; cada skin e capa pertence a quem a enviou e nada disso é distribuído no APK.
- Os nomes **Forge, NeoForge, Fabric, Quilt, OptiFine, Modrinth e CurseForge** pertencem aos seus respectivos donos e aparecem
  apenas para indicar compatibilidade.

## Como corrigir ou acrescentar um aviso

Se você é autor de algum projeto citado e viu um erro (licença, link ou nome), abra uma *issue* neste repositório que corrigimos.
