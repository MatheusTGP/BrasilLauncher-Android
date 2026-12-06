# Build do Mesa (Zink e Turnip)

Receita usada para gerar as bibliotecas do Mesa que o BrasilLauncher traz, a partir do código oficial
(<https://archive.mesa3d.org/>). Roda num container Linux com o NDK r27d.

| Biblioteca no app | Mesa | O que é |
|---|---|---|
| `libOSMesa_25.so` (arm64-v8a, armeabi-v7a, x86_64) | 25.0.7 | Zink sobre OSMesa: o renderizador **VulkanZink** |
| `libvulkan_freedreno_26.so` (arm64-v8a) | 26.3.1 | Turnip (Vulkan para Adreno): driver **Turnip (Mesa 26.3)** |
| `libEGL_mesa26.so` + `libgallium_mesa26.so` (arm64-v8a, armeabi-v7a, x86_64, x86) | 26.3.1 | Zink com Kopper: o renderizador **Kopper Zink** |
| `libOSMesa_8.so` | 23.0.4 | VulkanZink **Legado** (veio do projeto original, não é gerado aqui) |
| `libvulkan_freedreno.so` | 24.3.4 | Turnip padrão (veio do projeto original) |

O Mesa 25.0.x é o último com o OSMesa (removido na 25.1), por isso o Zink fica nele. O Turnip não depende do
OSMesa e usa o Mesa mais novo.

## Como gerar

```powershell
docker build -t brasil-mesa-build BrasilLauncher/tools/mesa
docker run --rm -v mesa-src:/src -v "${PWD}/BrasilLauncher/tools/mesa:/scripts:ro" -v "${PWD}/BrasilLauncher/tools/mesa/patches:/patches:ro" -v "${PWD}/mesa-out:/out" brasil-mesa-build bash /scripts/build.sh turnip 26.3.1 arm64-v8a
docker run --rm -v mesa-src:/src -v "${PWD}/BrasilLauncher/tools/mesa:/scripts:ro" -v "${PWD}/BrasilLauncher/tools/mesa/patches:/patches:ro" -v "${PWD}/mesa-out:/out" brasil-mesa-build bash /scripts/build.sh osmesa 25.0.7 arm64-v8a
docker run --rm -v mesa-src:/src -v "${PWD}/BrasilLauncher/tools/mesa:/scripts:ro" -v "${PWD}/BrasilLauncher/tools/mesa/patches:/patches:ro" -v "${PWD}/mesa-out:/out" brasil-mesa-build bash /scripts/build.sh kopper 26.3.1 arm64-v8a
```

Depois copie `mesa-out/turnip/arm64-v8a/libvulkan_freedreno.so` para `src/main/jniLibs/arm64-v8a/libvulkan_freedreno_26.so`
e `mesa-out/osmesa/<abi>/libOSMesa.so` para `src/main/jniLibs/<abi>/libOSMesa_25.so`. O Kopper sai com os nomes finais:
copie `mesa-out/kopper/<abi>/*.so` para `src/main/jniLibs/<abi>/` (o `build.sh` aceita `arm64-v8a`, `armeabi-v7a`,
`x86_64` e `x86`; troque a ABI no fim do comando). Ele usa uma cópia própria do código
(`mesa-26.3.1-kopper` no volume), com os patches de `patches/kopper-26.3.1.*` (explicados em `docs/ZINK.md`).

## Patches (`patches/osmesa-25.0.7.sh`)

Aplicados uma vez, logo depois de extrair o código:

1. **`VULKAN_PTR`** (zink_screen.c): o Zink usa o handle do Vulkan que o launcher já abriu (o Turnip ou o do sistema),
   como os builds do PojavLauncher. Sem isto ele abriria o `libvulkan.so` do sistema sozinho.
2. **atrace** desligado (cpu_trace.h): sem `-Dplatforms=android` não existe `libcutils`.
3. **os_misc.c**: `log/log.h` e `cutils/properties.h` (AOSP) trocados por `android/log.h` e `sys/system_properties.h` (NDK).
4. **Zink no alvo OSMesa** (targets/osmesa/meson.build): o alvo só ligava o softpipe; agora liga o Zink e o xmlconfig.
5. **x86_64**: sem o despacho em assembly do glapi (precisa de uma variável TLS que o Android não tem).
6. **Tela NULL** (frontends/osmesa/osmesa.c): se o Zink não conseguir criar a tela (driver Vulkan sem o que ele
   exige), `OSMesaCreateContext` devolve NULL em vez de cair com SIGSEGV dentro de `st_api_create_context`.
   O launcher então mostra o erro.
7. **Cache de shaders no Android** (util/disk_cache_os.c): no Mesa 25 o cache em disco é sempre desligado no Android
   (lá quem guarda é o EGL do sistema, que o launcher não usa). Troca pela regra do Mesa 26: desligado por padrão,
   ligado com `MESA_SHADER_CACHE_DISABLE=false`. O Turnip 26.3 já segue essa regra sem patch. O launcher passa
   `MESA_SHADER_CACHE_DISABLE=false` e `MESA_SHADER_CACHE_DIR=<files>/mesa_shader_cache` para o jogo
   (`JREUtils.setRendererEnv`); sem isso a pasta ficava vazia e os shaders eram compilados de novo a cada abertura.

Patches e opções só valem para um código recém-extraído: para reaplicar, apague `mesa-<versão>` do volume
`mesa-src` (o `build.sh` extrai e aplica de novo).

## Opções do build que não podem faltar

Descobertas testando num POCO X3 Pro (Adreno 640, Android 13). Sem elas o build compila, mas não funciona:

- **`-Dandroid-strict=false` (Turnip).** Com o padrão (`true`), o Mesa só expõe as extensões KHR permitidas para o
  `platform-sdk-version` (26 aqui). Isso esconde `VK_KHR_timeline_semaphore`, `VK_KHR_synchronization2`,
  `VK_KHR_dynamic_rendering`, `VK_KHR_maintenance4` e outras: o Zink desiste sem log nenhum e o Vulkan do
  Minecraft 26.x diz "Device missing capabilities". Com `false`, o Turnip 26.3 expõe 164 extensões no Adreno 640
  (o Turnip 24.3 antigo expõe 134).
- **`-Wl,--build-id=sha1` (OSMesa).** O Mesa só põe o build-id nos drivers, não no alvo OSMesa. O Zink usa o
  build-id para identificar o cache de shaders em disco (`build_id_length`); sem a nota ele cai com SIGSEGV ao
  criar a tela.

## Como conferir um driver no aparelho

`vkprobe` (um C de ~60 linhas, não versionado) abre o `libvulkan_freedreno*.so` pelo símbolo `HMI` (a interface de
HAL do Android), cria uma instância e lista a versão e as extensões. Compile com o clang do NDK
(`aarch64-linux-android26-clang vkprobe.c -ldl`), envie para `/data/local/tmp` e rode passando o caminho do `.so`
(a pasta `lib/arm64` do app). `/dev/kgsl-3d0` é acessível pelo shell do adb.

Para traduzir um endereço de um crash (`libOSMesa_25.so+0x...` no `hs_err_pid*.log`), use o `.so` com símbolos
que fica na pasta do build:

```powershell
docker run --rm -v mesa-src:/src brasil-mesa-build bash -c '$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-symbolizer --obj=/src/mesa-25.0.7/build-osmesa-arm64-v8a/src/gallium/targets/osmesa/libOSMesa.so 0x701f88'
```
