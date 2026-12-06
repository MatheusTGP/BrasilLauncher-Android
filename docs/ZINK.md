# VulkanZink: como funciona

O VulkanZink roda o OpenGL do Minecraft sobre Vulkan. O **Zink** (Mesa) traduz as chamadas de OpenGL para Vulkan;
no Adreno, o Vulkan vem do **Turnip** (driver Vulkan livre do Mesa) em vez do driver da Qualcomm.

O Zink do launcher roda dentro do **OSMesa**: uma biblioteca de OpenGL "fora da tela", sem EGL. O OSMesa desenha
num buffer da memória, e a ponte do launcher copia esse buffer para a superfície do jogo.

```
Minecraft (LWJGL) ── OpenGL ──> libOSMesa_25.so (Zink) ── Vulkan ──> Turnip (libvulkan_freedreno*.so) ──> GPU
        │                              │
        │ GLFW (até 1.21.x)            │ OSMesaMakeCurrent(buffer da ANativeWindow)
        │ SDL  (26.x)                  ▼
        └──> ponte do launcher (egl_bridge.c + ctxbridges/osm_bridge.c) ── ANativeWindow_lock/unlockAndPost ──> tela
```

## As peças

| Peça | Arquivo | Escolha no app |
|---|---|---|
| Zink novo (Mesa 25.0.7) | `jniLibs/<abi>/libOSMesa_25.so` | Renderizador **VulkanZink** |
| Zink antigo (Mesa 23) | `jniLibs/<abi>/libOSMesa_8.so` | Renderizador **VulkanZink Legado** |
| Turnip novo (Mesa 26.3.1) | `jniLibs/arm64-v8a/libvulkan_freedreno_26.so` | Driver **Turnip (Mesa 26.3)** |
| Turnip padrão (Mesa 24.3.4) | `jniLibs/arm64-v8a/libvulkan_freedreno.so` | Driver **Turnip** |

Os dois renderizadores usam o id `vulkan_zink` (é o que o código nativo confere); o launcher os diferencia pelo
UUID (`renderer/renderers/VulkanZinkModernRenderer.kt` e `VulkanZinkRenderer.kt`). Como as bibliotecas são geradas
está em [`BrasilLauncher/tools/mesa/README.md`](../BrasilLauncher/tools/mesa/README.md).

## Inicialização

1. `JREUtils.setRendererEnv` põe no ambiente do jogo: `POJAV_RENDERER=vulkan_zink`, `LIB_MESA_NAME` (qual OSMesa),
   `DRIVER_PATH` (pasta do Turnip escolhido, preparada por `DriverPluginManager.preparedPath`), o cache de shaders
   (`MESA_SHADER_CACHE_DIR`) e, se ligado nas configurações, `mesa_glthread=true`.
2. `pojavInitOpenGL()` (`egl_bridge.c`): abre o Vulkan (`load_vulkan`: o Turnip num namespace próprio, ou o
   `libvulkan.so` do sistema) e passa o handle em `VULKAN_PTR`; põe `GALLIUM_DRIVER=zink`; carrega o OSMesa
   (`osmesa_loader.c`) e escolhe a tabela de funções da ponte OSMesa.
3. Contexto: `pojavCreateContext` → `osm_init_context` → `OSMesaCreateContext`. Aqui o Zink cria a "tela": abre
   o Vulkan por `VULKAN_PTR` (patch do launcher no Mesa), escolhe o aparelho, cria o dispositivo.
4. Cada quadro: `pojavSwapBuffers` → `osm_swap_buffers`: trava a superfície (`ANativeWindow_lock`), aponta o
   OSMesa para o buffer dela, `glFinish` e `ANativeWindow_unlockAndPost`.

## Minecraft até 1.21.x (GLFW)

O LWJGL usa o GLFW do launcher (`jre_lwjgl3glfw`), que chama `pojavInit`, `pojavCreateContext`,
`pojavMakeCurrent`, `pojavSwapBuffers` e `pojavSwapInterval` diretamente.

## Minecraft 26.x (SDL)

O 26.x troca o GLFW pelo SDL3 e cria o OpenGL com `SDL_GL_*`. O SDL no Android só sabe criar OpenGL pelo EGL do
aparelho, que não tem nada a ver com o OSMesa. Sem tratamento, dava `Failed to create backend OpenGL:
glGetError mismatch`: o Minecraft compara o `glGetError` que o LWJGL acha (no OSMesa) com o que o
`SDL_GL_GetProcAddress` devolve (no driver da Qualcomm).

`jni/native_hooks/sdl_window_hook.c` (seção "OpenGL pelo OSMesa") resolve isso quando `POJAV_RENDERER=vulkan_zink`:

- **Funções `SDL_GL_*`.** O LWJGL acha as funções do SDL por `dlsym`; o hook de `dlsym` (`dlopen_hook.c` →
  `sdlDlsymProxy`) troca estas pela versão do launcher, que chama a mesma ponte do GLFW:

  | Função do SDL | O que faz no modo OSMesa |
  |---|---|
  | `SDL_GL_LoadLibrary` | liga a ponte uma vez (`pojavInitOpenGL`) |
  | `SDL_GL_GetProcAddress` | `OSMesaGetProcAddress` e, se não achar, `dlsym` no OSMesa (mesma ordem do LWJGL, então o `glGetError` bate) |
  | `SDL_GL_CreateContext` | `pojavCreateContext` (compartilha com o atual se `SDL_GL_SHARE_WITH_CURRENT_CONTEXT`) e deixa atual |
  | `SDL_GL_MakeCurrent` | `pojavMakeCurrent` |
  | `SDL_GL_SwapWindow` | `pojavSwapBuffers` (conta o FPS) |
  | `SDL_GL_SetSwapInterval` / `GetSwapInterval` | `pojavSwapInterval` / valor guardado |
  | `SDL_GL_GetCurrentContext` / `GetCurrentWindow` | contexto atual da ponte / última janela |
  | `SDL_GL_ExtensionSupported` | `glGetStringi(GL_EXTENSIONS, i)` |
  | `SDL_GL_DestroyContext` | só tira o contexto de uso (ver abaixo) |
  | `SDL_GL_UnloadLibrary` | nada |

  `SDL_GL_SetAttribute` e `SDL_GL_GetAttribute` continuam no SDL real: o Minecraft só guarda os atributos
  (OpenGL 3.3 core, compartilhar contexto) e os lê de volta.
- **Janela sem `SDL_WINDOW_OPENGL`.** O Minecraft cria a janela com essa flag, e o SDL ligaria uma superfície EGL
  na mesma `ANativeWindow` que o OSMesa trava com `ANativeWindow_lock` (uma superfície só aceita um dos dois). No
  modo OSMesa a flag é tirada (em `SDL_CreateWindow` e `SDL_CreateWindowWithProperties`) e a dica
  `SDL_VIDEO_EXTERNAL_CONTEXT=1` é ligada.
- **Contexto nunca é destruído de verdade.** No OSMesa o primeiro contexto atual vira o "bundle" que guarda a
  superfície principal (`mainWindowBundle`); destruí-lo deixaria a ponte sem janela. O Minecraft só destrói o
  contexto ao fechar o jogo.
- **O GLFW não pode desativar o contexto do SDL.** O LWJGL do Pojav chama `glfwMakeContextCurrent(GLFW.mainContext)`
  dentro de `GL.createCapabilities` (`fixPojavGLContext`). No 26.x o GLFW nunca criou janela, `mainContext` é 0 e
  isso virava `pojavMakeCurrent(NULL)`, tirando o contexto de uso ("There is no OpenGL context current in the
  current thread"). O hook liga `pojavSetSdlOwnsContext(true)`: daí em diante `pojavMakeCurrent(NULL)` é ignorado,
  e o SDL ativa/desativa por `pojavSdlMakeCurrent` (`egl_bridge.c`).
- **Perfil.** O OSMesa cria contexto de compatibilidade, não "core". O Minecraft pede 3.3 core, mas só precisa
  que as funções existam; com `MESA_GL_VERSION_OVERRIDE=4.6` o Zink expõe OpenGL 4.6.

Os outros renderizadores (Krypton, MobileGlues, Kopper...) não passam por nada disso: continuam no EGL do SDL.

## Diagnóstico

- **Log do jogo** (`latestlog.txt`): `AdrenoSupp: Loaded Turnip` = o Turnip foi aberto. O aviso `could not find
  symbol 'OSMesaFlushFrontbuffer'` é normal no Zink novo (função do patch antigo do Pojav, que a ponte não usa).
- **Logcat**, tag `SDL_Hook`: `SDL OpenGL goes through OSMesa`, `OSMesa bridge ready for SDL`,
  `OSMesa context ... created`. Tag `MESA`: mensagens do Turnip.
- **`hs_err_pid*.log`** (na pasta da versão): pilha nativa; os endereços `libOSMesa_25.so+0x...` são traduzidos
  com o `llvm-symbolizer` (comando no README do Mesa).
- **"OSMesa: o driver Gallium (Zink) nao criou a tela"** = o Zink não aceitou o driver Vulkan (falta extensão ou
  recurso). Confira o driver com o `vkprobe` (README do Mesa).

## Situação dos testes (27/11/2026, POCO X3 Pro, Adreno 640, Android 13)

| Versão | VulkanZink + Turnip 26.3 |
|---|---|
| 1.20.1 (GLFW) | Funciona: entra no mundo, ~21 FPS |
| 26.3 (SDL) | Funciona: entra no mundo, ~28 FPS |

Por que o FPS não é alto: o OSMesa não tem swapchain. A cada quadro a ponte espera a GPU terminar (`glFinish`), e o
Zink copia a imagem inteira da GPU para a memória da superfície (~10 MB em 2400x1080). A GPU fica parada esperando
a CPU e vice-versa. O Kopper Zink apresenta pelo swapchain do Vulkan, sem essa cópia.

No emulador x86_64 nenhum dos Zinks abre (o Vulkan do emulador não serve para o Zink); teste em aparelho.

## Kopper Zink (Mesa 26.3)

O mesmo Zink, mas sem o OSMesa: em vez de desenhar num buffer da CPU e copiar cada quadro para a tela, o **Kopper**
cria um swapchain Vulkan na própria `ANativeWindow` (`vkCreateAndroidSurfaceKHR`) e apresenta direto por ele. Some o
`glFinish` + cópia de ~10 MB por quadro que limita o VulkanZink.

| Peça | Arquivo | Escolha no app |
|---|---|---|
| Kopper Zink novo (Mesa 26.3.1) | `jniLibs/arm64-v8a/libEGL_mesa26.so` + `libgallium_mesa26.so` (Zink e glapi dentro) | Renderizador **Kopper Zink** |
| Kopper Zink antigo (Mesa 23.0.4) | `libs/kopper-zink-release.aar` (`libEGL_mesa.so`, `libzink_dri.so`, `libglapi.so`) | **Kopper Zink Legado** |
| Ponte comum | `libglxshim.so` (do .aar) | — |

Os dois usam o id `opengles3_desktopgl_zink_kopper` (é por ele que o `egl_bridge.c` abre o Vulkan/Turnip e liga o
Zink) e diferem pelo UUID e pelo EGL (`POJAVEXEC_EGL`). O `libglxshim.so` só exporta `glXGetProcAddress` e repassa para
o `eglGetProcAddress` do EGL escolhido.

**Por que precisa de patch.** O Mesa oficial não tem Kopper no Android: o `platform_android.c` só abre o Zink pelo caminho
"swrast" (cópia pela CPU) e o `egl_dri2.c` desliga o Kopper no Android de propósito. O Kopper do Amethyst/Zalith é o
Mesa 23.0.4 com 14 commits do Swung0x48 (gitlab.freedesktop.org/Swung0x48/mesa). O
[`kopper-26.3.1.py`](../BrasilLauncher/tools/mesa/patches/kopper-26.3.1.py) faz o mesmo no 26.3:

1. **zink**: tipo `KOPPER_ANDROID` e superfície por `VK_KHR_android_surface`;
2. **dri**: compila o `kopper.c` no Android (antes ia o `kopper_stubs.c`);
3. **EGL Android**: sem dispositivo DRM (`MESA_ANDROID_NO_KMS_SWRAST=1`, o caso do Adreno com KGSL) e com
   `MESA_LOADER_DRIVER_OVERRIDE=zink`, abre o Zink com o loader do Kopper (entrega a `ANativeWindow`), troca de buffers
   por `kopperSwapBuffers` e intervalo de troca pelo swapchain;
4. **EGL**: aceita a API OpenGL de desktop no Android;
5. **zink**: `VULKAN_PTR`, como no OSMesa;
6. **dri**: exporta as variáveis TLS do glapi com os nomes do TLS emulado (`__emutls_v.*`, API 26);
7. **nomes próprios** (`libgallium_mesa26.so`, `libEGL_mesa26.so`) para não colidir com o Legado no APK;
8. **sem `libhardware.so`** (privada do Android): o `hw_get_module` do gralloc é procurado em tempo de execução, e o
   Kopper segue sem gralloc (ele apresenta pelo Vulkan).

**Resultado (28/11/2026, POCO X3 Pro, Adreno 640, Turnip 26.3):** 1.12.2 com OpenGL 4.6 a **~141 FPS** (o VulkanZink,
que copia cada quadro pela CPU, fazia ~21 FPS na 1.20.1). Com OptiFine + BSL v7.0: shaders funcionando a ~11 FPS.
26.3 Fabric + Sodium + Iris com o Complementary Reimagined: funciona (backend OpenGL do jogo; o SDL usa a ponte do
launcher, como no VulkanZink: `sdl_window_hook.c` pega os endereços do `libglxshim.so`, a mesma biblioteca do LWJGL).

Dependências do resultado: só bibliotecas públicas do NDK (`liblog`, `libnativewindow`, `libsync`, `libz`, `libm`,
`libdl`, `libc`); não precisa mais do `libcutils.so` que o Legado traz.

## Minecraft 26.x com o backend Vulkan do próprio jogo

O 26.x tem um backend Vulkan próprio (RenderPearl). Com o backend do jogo em Vulkan, o Minecraft fala direto com o
Turnip: não passa pelo Zink nem pelo OSMesa (sem tradução de OpenGL e sem a cópia por quadro), então o renderizador
OpenGL escolhido no launcher não é usado; só o driver Vulkan importa. O SDL recebe o mesmo carregador Vulkan do
launcher (`VULKAN_PTR`, item 3 do `sdl_window_hook.c`).

Funciona no Adreno 640 com o **Turnip (Mesa 26.3)** desde a correção do `android-strict`: o log mostra
`Using graphics backend Vulkan, using drivers: 1.3.363 turnip Mesa driver Mesa 26.3.1`, a ~60 FPS na 26.3
(contra ~28 FPS com o VulkanZink em OpenGL, no mesmo aparelho). Antes dela o jogo
recusava o aparelho ("Device missing capabilities": faltavam `VK_KHR_dynamic_rendering` e
`VK_KHR_synchronization2`).

## Problemas encontrados e corrigidos (27/11/2026, POCO X3 Pro, Adreno 640)

| Sintoma | Causa | Correção |
|---|---|---|
| 26.3: `glGetError mismatch`, depois `Device missing capabilities` | SDL criava OpenGL pelo EGL; o Turnip 26.3 escondia extensões KHR | Ponte SDL → OSMesa; Turnip com `-Dandroid-strict=false` |
| 1.20.1: SIGSEGV em `st_api_create_context` | Zink falhava sem log (faltava `VK_KHR_timeline_semaphore`) e o OSMesa usava a tela NULL | `android-strict=false`; patch 6 do OSMesa (devolve NULL) |
| 26.3: "There is no OpenGL context current in the current thread" | `fixPojavGLContext` do LWJGL desativava o contexto (GLFW `mainContext` = 0) | `pojavSetSdlOwnsContext` / `pojavSdlMakeCurrent` |
| Cache de shaders vazio (`mesa_shader_cache` com 0 arquivos depois de várias aberturas) | O Mesa desliga o cache em disco no Android | `MESA_SHADER_CACHE_DISABLE=false` no ambiente; patch 7 no Mesa 25 |
| Shaders do OptiFine (1.12.2): tela preta, "Failed creating framebuffer", `GL_INVALID_*` com argumentos sem sentido no logcat (tag `Mesa`) | O `GLCapabilities.java` do LWJGL 3.3.3 (`jre_lwjgl3glfw`) não tinha a `EXT_framebuffer_blit_layers`: 2 funções a menos que o `liblwjgl_opengl.so`, e toda função de extensão depois da posição 1733 chamava a vizinha (as de framebuffer `EXT` do OptiFine) | `GLCapabilities.java` do ZalithLauncher2 nos dois LWJGL (3.3.3: 2225 funções; 3.4.1: 2233, estava 10 posições defasado), com a chamada ao `PojavRendererInit` mantida |
| Shaders: "no function with name 'texture2DLod'" | O Mesa só aceita `texture*Lod` fora do vertex shader com `ARB_shader_texture_lod`; os drivers de PC aceitam sempre | Patch 9 do Kopper (só GLSL de desktop). O `force_glsl_extensions_warn` resolvia, mas derrubava o linker (`cross_validate_globals`) |
| 1.20.1: SIGSEGV em `build_id_length` | `libOSMesa_25.so` sem nota de build-id (o cache de shaders do Zink precisa dela) | `-Wl,--build-id=sha1` no link |
