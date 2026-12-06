# TextureViewer

Biblioteca **Kotlin/JVM pura** para ver texturas e modelos de resource packs do Minecraft: Java Edition, em 2D e em 3D.
Não depende do Android, do BrasilLauncher nem de outro módulo: serve a qualquer programa. Quem usa fornece só a decodificação
de PNG (`ImageCodec`) e desenha as malhas (`MeshPart`) como quiser (OpenGL, Vulkan, Java2D...).

## O que faz

| Pacote | O que faz |
|---|---|
| `source` | `PackSource`: `.zip` (também zip com tudo dentro de uma pasta), pasta, memória e **camadas** (o pack do usuário na frente, o jar do Minecraft atrás: o que o pack não traz cai no original) |
| `pack` | `ResourcePack`: `pack.mcmeta` (formato, descrição em texto ou componente), ícone, namespaces, lista de texturas por categoria (formato novo `block`/`item` e antigo `blocks`/`items`), animada ou não, resolução do pack (16x, 32x, 64x...) |
| `model` | `ModelResolver`: modelos JSON com `parent`, variáveis `#textura`, `elements`, `display` e os pais embutidos; `BlockStateResolver`: variantes e multipart; `ItemDefinitionResolver`: `items/*.json` das versões 1.21.4+ |
| `mesh` | `ModelMesher`: modelo -> malha 3D (rotação de elemento, rotação x/y do blockstate, UV padrão, `rescale`); itens planos ganham a espessura de 1 pixel como no jogo |
| `preview` | `PackPreview`: `block()`, `item()`, `model()`, `texture()` -> `PreviewResult` (malha, imagens, cores de bioma, vista inicial) |

## Compatibilidade

- Qualquer resolução (16x, 32x como o Faithful, 64x, 512x): UV é sempre relativo, a imagem pode ter qualquer tamanho.
- Versões antigas (1.8 a 1.12, pastas `blocks`/`items`) e novas (1.21.x, `items/*.json`).
- Pack só de texturas (sem modelos): a prévia usa o modelo do jogo (se você puser o jar na camada de trás) ou monta um cubo / item plano a partir das texturas.
- Animações: o primeiro quadro, pelo tamanho de quadro do `.mcmeta` ou pela tira quadrada.
- Baús, camas, cabeças e escudos são desenhados por código no jogo: a prévia avisa (`unsupported = "entity"`) em vez de mostrar errado.

## Como usar

```kotlin
val pack = ZipPackSource(File("Faithful32x.zip"))
val vanilla = ZipPackSource(File("1.21.4.jar"))
val preview = PackPreview(LayeredSource(listOf(pack, vanilla)), meuCodecDePng)
val espada = preview.item(ResourceId.parse("diamond_sword"))   // malha 3D + texturas
val pedra = preview.block(ResourceId.parse("stone"))
```
