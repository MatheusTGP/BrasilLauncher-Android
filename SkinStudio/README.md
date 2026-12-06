# SkinStudio

Biblioteca **Kotlin/JVM pura** para criar e editar skins do Minecraft: Java Edition. Não depende do Android, do BrasilLauncher
nem de outro módulo: serve a qualquer programa. Quem usa fornece só a leitura/gravação de PNG (`ImageCodec`) e desenha o boneco
(`PlayerMesh`) como quiser.

## O que faz

| Pacote | O que faz |
|---|---|
| `skin` | `SkinLayout`: o mapa da textura 64x64 (6 partes x 2 camadas = 12 caixas, 72 faces), classic e slim, simetria (`mirror`). `Skin`: pixels ARGB e tipo de braço. `SkinCodec`: importar (64x64 e o formato antigo 64x32, com detecção do braço) e exportar |
| `editor` | `SkinEditor`: lápis, borracha, linha, retângulo, balde (só dentro da face), conta-gotas, simetria, limite por camada, **desfazer/refazer** com pinceladas agrupadas e histórico limitado |
| `mesh` | `PlayerMeshBuilder`: o boneco em 12 caixas com UV, normais e pontos de giro (animação); `Poses`; `SkinPicker`: **do raio ao pixel** (tocar no boneco 3D para pintar) |
| `color` | `Colors` (HSV, tons, paleta) e `SkinTemplates` (em branco, guia colorido do mapa) |

## Garantias testadas (30 testes)

- Nenhuma face compartilha pixel e as áreas batem com o formato real (3264 px classic, 3136 slim).
- `mirror` é a sua própria inversa em todos os pixels do corpo.
- Todos os triângulos do boneco ficam virados para fora.
- Um raio no centro de **cada** pixel de **cada** face devolve esse pixel (ou outra peça que está na frente).
- Importar o que se exportou mantém todos os pixels e o tipo de braço.

## Como usar

```kotlin
val skin = SkinCodec.import(File("minha_skin.png").readBytes(), meuCodecDePng)   // 64x64 ou 64x32
val editor = SkinEditor(skin).apply { symmetry = Symmetry.MIRROR }
editor.beginStroke()
editor.pencil(10, 10, 0xFFB02E26.toInt(), size = 2)
editor.endStroke()                          // uma pincelada = um item do histórico
editor.undo()
val hit = SkinPicker.pick(skin, origemDoRaio, direcaoDoRaio)   // pixel que o toque acertou no boneco
File("saida.png").writeBytes(SkinCodec.export(skin, meuCodecDePng))
```
