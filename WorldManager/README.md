# WorldManager

Módulo do BrasilLauncher com **tudo sobre mundos do Minecraft: Java Edition**. Existe para o pacote do app não ficar
cada vez mais acoplado: o código de mundo mora aqui, o app só consome a API e cuida da interface.

Biblioteca **Kotlin/JVM pura** (sem Android e sem depender do BrasilLauncher). Por isso roda e testa rápido no computador.

```
:WorldManager        <- este módulo (lê arquivos de mundo)
:BrasilLauncher      <- o app: tela de mundos, mapa, inventário, regras e conquistas; depende de :WorldManager
```

## O que já tem

| Pacote | O que faz |
|---|---|
| `nbt` | Leitor de NBT (gzip, zlib ou cru), com limite de profundidade, de tamanho descomprimido e de listas/arrays |
| `level` | `LevelDatReader` -> `LevelInfo`: nome, último acesso, modo de jogo, hardcore, versão, seed, spawn e **posição do jogador** (do `level.dat` ou de `playerdata/`) |
| raiz | `WorldRepository.listWorlds(gameDir)` / `latestWorld(gameDir)` -> `WorldSummary` (pasta, nome, `icon.png`, último acesso, tamanho) |

Tudo é **só leitura**: nada aqui altera arquivos do mundo. Campo que a versão do jogo não tem vira `null`, nunca erro;
mundo com `level.dat` ilegível ainda aparece (pelo nome da pasta).

## Mapa do mundo

| Pacote | O que faz |
|---|---|
| `region` | `RegionFile` lê um `.mca` (cabeçalho de 4 KiB, setores, chunk em gzip/zlib/cru) só dos chunks pedidos; `RegionStore` mantém poucas regiões abertas. LZ4 (1.20.5+, opcional) e chunk externo `.mcc` ainda não são lidos |
| `chunk` | `ChunkReader` devolve a "superfície" de um chunk (cor, altura e profundidade da água por coluna) nos 3 formatos: 1.18+ (`sections/block_states`), 1.13 a 1.17 (`Level.Sections/Palette`, com e sem índices atravessando longs) e 1.2.1 a 1.12 (ids numéricos) |
| `map` | `BlockColors` (tabela própria nome/id -> cor), `MapSurface` (relevo por diferença de altura, água por profundidade), `MapRenderer` (lê do centro para fora, cancelável, com progresso; Nether começa abaixo do teto de bedrock) e `DimensionFolders` (layouts antigo e novo de pastas) |

Validado com mundos reais das versões 1.2.5, 1.7.10, 1.8.9 e 1.20.1 (441 chunks em 78 a 295 ms). Verificação manual: `RealWorldCheck` (veja o comentário na classe).

## Jogador, mundo e conquistas

| Pacote | O que faz |
|---|---|
| `json` | `Json.parse` (Map/List/String/Long/Double/Boolean/null), com limite de profundidade |
| `text` | `Translations` (arquivo de idioma `.json` 1.13+ ou `.lang` até a 1.12; detecta pelo conteúdo, pois no assets o arquivo tem o nome do hash), `Prettify` (id -> "Nome Bonito") e `AssetIndex` (acha o idioma pelo `assets/indexes/<id>.json`; quem usa passa a pasta `assets`) |
| `items` | `ItemNames` (nome pela tradução do jogo, tabela de ids numéricos até a 1.7, variantes por "dano" e chaves antigas `item.xxx.name`/`tile.xxx.name`) e `ItemIcons(jar)` (textura PNG do item dentro do jar da versão) |
| `player` | `PlayerReader.read(mundo)` -> `PlayerData`: modo, vida, fome, XP, posição, reaparecimento, **local da última morte** (1.19+), inventário (3x9, barra, armadura, mão secundária) e baú do Ender, nos 4 formatos de item (ids numéricos, ids com nome + dano, `tag`, `components`) |
| `info` | `WorldSettingsReader` -> `WorldSettings`: dificuldade (e travada), hardcore, comandos, **hora do dia** (`DayClock`: relógio, fase, dia), clima, **gamerules** (com o padrão, para destacar as mudadas) e pacotes de dados |
| `advancements` | `AdvancementReader` (`advancements/*.json` 1.12+ e `stats/*.json` 1.7 a 1.11), `AdvancementCatalog.fromJar` (título, ícone, tipo e categoria vindos do jar) e `AdvancementViews.achieved` (só as conquistadas, já com texto traduzido) |

O módulo **não sabe onde estão** o jar, a pasta `assets` nem o idioma do usuário: o programa que usa passa o `File`/`Translations`. No BrasilLauncher isso fica em `worlds/WorldContext.kt`.

**Itens de mods:** `ModAssets(jars)` lê textura e texto dos jars da pasta `mods` (`assets/<modid>/`). A textura vem do modelo do item (`models/item`, seguindo `parent` e variáveis `#`), da definição nova `items/*.json` (1.21.4+) ou de um PNG com o nome do item; o nome vem de `lang/<idioma>.json` (ou `.lang` nas versões antigas), com inglês de reserva. Passe-o ao `ItemIcons(jar, mods)` e junte os textos com `Translations + Translations`. Leve: nenhum jar é aberto sem pedido, o índice (qual jar tem qual modid) lê só a lista de nomes (34 ms para 65 jars) e no máximo 6 zips ficam abertos. Verificação manual com jars reais: `RealModCheck` (`WM_REAL_MODS`).

Limites conhecidos: itens de mods só funcionam com id com nome (`modid:item`, 1.8+); mods de 1.2.5/1.7 usam ids numéricos e aparecem como "legacy:N". Blocos de mod com modelo 3D/código ficam só com as iniciais. nomes de itens das versões antigas só saem traduzidos para os itens comuns (tabela `LEGACY_INTERNAL`); os outros ficam em inglês formatado. Sem o jar, os itens aparecem sem ícone (só as iniciais).

## O que ainda falta

- Cor de bioma (grama, folhas e água usam um verde/azul fixo), LZ4, mundos pré-1.2.1 (`.mcr`), marcadores de cama/ponto de reaparecimento e leitura da altura do mundo por mod/dimensão customizada com altura diferente.

## Testes

```
./gradlew :WorldManager:test
```

`NbtTestWriter` (em `src/test`) gera arquivos NBT de teste; o módulo em si só lê.

## Regra do módulo

Nada de `android.*`, nada de classes do BrasilLauncher. Se precisar de algo do app, receba por parâmetro.
