# RustEngine

O Minecraft Java em Rust (**Starling**, baseado no **Horizon**; MIT) rodando **dentro** do BrasilLauncher, sem o APK externo.

- Não usa JVM, LWJGL nem os renderizadores do launcher (GL4ES, Zink...). O jogo é a biblioteca nativa `libhorizon_android.so`
  (NativeActivity, wgpu/Vulkan) e roda no processo `:rustengine`.
- Só existe uma versão: **Minecraft Java 26.3**. Os arquivos do jogo são baixados da Mojang e preparados no aparelho na
  primeira execução (o Starling baixa um JRE 25 só para isso).
- Pasta de dados: `/sdcard/RustEngine` (com permissão de armazenamento) ou a pasta interna do app.

## Uso no launcher

```kotlin
if (RustEngine.isSupported(context)) RustEngine.launch(context)
else Toast.makeText(context, RustEngine.unsupportedReason(context), Toast.LENGTH_LONG).show()
```

## Obter a biblioteca (não versionada)

```sh
python RustEngine/tools/sync_engine.py --from-apk starling-0.8.0-arm64-v8a.apk   # extrai de um APK do Starling
python RustEngine/tools/sync_engine.py --starling C:/dev/starling                 # ou compila de um clone
```

## Pacote Java `io.github.juanluci.starling`

Não renomear: os nomes das funções JNI da `.so` são `Java_io_github_juanluci_starling_*`. Alterações em relação ao Starling:
pasta `RustEngine` em vez de `Starling*`, auto-atualização do APK desativada (`installUpdate`/`releaseBuild`), manifesto sem
intent-filters nem ícone de launcher e Activities em processos próprios.

Licença do Starling: `third_party/STARLING_LICENSE_MIT` (mantenha o aviso ao distribuir).

## Minecraft 26.3 do próprio launcher

`RustEngine.useLauncherGameFiles()` copia a 26.3 já baixada no launcher (JSON, jar, bibliotecas e assets) para a pasta que o
Starling usa. O Starling confere o SHA-1 de cada arquivo e só baixa o que faltar (por exemplo o jar do servidor), então copiar
nunca estraga nada: arquivo diferente do esperado é baixado de novo.

## Licenças

Starling/Horizon: MIT (`third_party/STARLING_LICENSE_MIT`). Avisos de terceiros embutidos na `.so` (wgpu, naga, mimalloc, Create,
Iris...): `third_party/STARLING_THIRD_PARTY_NOTICES.md` e `third_party/licenses/`. O BrasilLauncher é GPLv3, compatível com MIT.
O Minecraft pertence à Mojang/Microsoft: o motor não contém arquivos do jogo, que vêm da conta/cópia do próprio jogador.

## Motor próprio no Android (Minecraft 1.0)

- `engine/` compila para `libmcrust.so` com `cargo ndk -t arm64-v8a -t x86_64 --platform 26 -o ../src/main/jniLibs build -p mcr-app --lib --release`
  (use `--lib`: o binário de desktop não liga no Android). O áudio usa o `oboe` (C++); o `build.rs` liga a `libc++abi`.
- O launcher passa à `McRustActivity` o jar da versão, a pasta de assets do launcher (`indexes/` + `objects/`, de onde saem os sons e a
  música) e o índice (`assetIndex.id` do JSON da versão). As opções ficam em `<filesDir>/mcrust/options.txt`.
- Controles de toque: o layout "Bedrock Touch" do BrasilLauncher (`engine/mcr-app/assets/touch_bedrock.json`, o mesmo JSON dos
  controles do launcher): setas com diagonais, Hit, Use, pular, agachar, correr, E, Q e os botões do topo. Arrastar no resto da tela
  olha; tocar na barra de itens escolhe o espaço. Com o inventário aberto ficam só o E e o Esc; o Voltar do Android é o Esc. Nos menus o
  toque é um clique; nas telas de inventário o toque longo é o botão direito.
- `RustEngineDemo/` é um app mínimo (~40 MB) só para testar o motor no emulador sem instalar o launcher inteiro:
  `gradlew :RustEngineDemo:assembleDebug -Darch=x86_64`, depois `adb push client.jar` para `/sdcard/Android/data/com.matheustgp.rustenginedemo/files/mcr/`
  e `adb push engine/.local/assets /data/local/tmp/mcr-assets` (sons).
- No build de debug do launcher, a `McRustActivity` é exportada (`BrasilLauncher/src/debug/AndroidManifest.xml`) para `adb shell am start`.
