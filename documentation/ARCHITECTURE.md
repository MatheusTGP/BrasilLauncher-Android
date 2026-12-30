# Arquitetura: Forge, OptiFine e distribuição

## Instalação do Forge

`ForgeSource.download()` baixa o instalador, prepara o perfil de versão e retorna um `InstallOutcome.RunInstaller`. A
seleção do comando é feita em `ForgeSource.kt`:

- Minecraft 1.13+ e 26.x usam o comando headless já suportado pelo instalador SimpleInstaller 2.x.
- A build exata `1.12.2-14.23.5.2864` também usa headless.
- Outras builds com instalador seguem pelo `GuiInstall.forge()`, mantendo o caminho gráfico e o agente Forge já existentes.
- Builds antigas sem instalador seguem o caminho legado; não são alteradas por essa exceção.

`GuiInstall.forgeHeadless()` executa o JAR com `--installClient "<diretório do jogo>"`, ativa a exibição do log e desativa o
SecurityManager para essa execução. Isso evita depender dos cliques simulados na interface do instalador. O problema
documentado no código ocorria em `Agent.handleForgeButton`: um botão sem texto podia levar o agente a um
`NullPointerException`, e o perfil de Forge não era gravado. O código do agente faz parte do instalador externo; esta correção
escolhe um caminho que não precisa dele para as builds afetadas.

## Instalação combinada Forge + OptiFine

`ModLoaderPanel` apresenta a escolha entre Forge sozinho e Forge com uma build de OptiFine compatível. Em
`ModLoaderInstaller`, o JAR do OptiFine é baixado antes de iniciar o Forge e fica registrado como pendente em
`ForgeOptiFine`. Após a criação do JSON da versão do Forge e a atualização da lista de versões, `applyPending()` configura
isolamento para essa instância e move o OptiFine para a pasta `mods` dela.

O caminho headless altera somente a forma de executar o instalador Forge. O OptiFine continua sendo aplicado posteriormente
como mod na versão Forge isolada. O usuário relatou sucesso em testes manuais no Motorola moto g34 5G tanto com Forge
`1.12.2-14.23.5.2864` sozinho quanto com Forge + OptiFine. Esses relatos não são testes automatizados; não foram informados
versão do Android, Java, build do OptiFine, procedimento ou logs para reprodução independente.

## Workflows e artefatos

### `Debug APK` — `.github/workflows/debug.yml`

O workflow é executado manualmente ou em `push` (com os filtros de caminho declarados no YAML). O job `debug` usa uma matriz
com `all`, `arm64`, `arm`, `x86_64` e `x86`, compila APK de debug e publica um artefato Actions de cada arquitetura. Os
artefatos ficam disponíveis por 14 dias.

O job `release-arm64` depende de `debug`; portanto, só começa depois que o job de build/matriz termina com sucesso. Ele baixa
`BrasilLauncher-debug-arm64`, seleciona o APK `*-arm64-v8a.apk` e o copia para `BrasilLauncher-debug-arm64.apk`. Em seguida
`gh release create` publica esse arquivo numa Release na ref/commit da execução. A tag é
`debug-${GITHUB_RUN_NUMBER}-${GITHUB_RUN_ATTEMPT}`. O comando atual contém `--prerelease` e não contém `--latest`.

Permissões explícitas:

- `debug`: `contents: read`.
- `release-arm64`: `contents: write`, necessário para criar a Release e enviar o ativo com `github.token`.

A regra `concurrency` que agrupava execuções por ref e usava `cancel-in-progress: true` foi removida. A intenção foi evitar
que um novo push cancelasse builds ou publicações anteriores ainda em andamento. Isso não impede que uma execução falhe por
outra causa, como indisponibilidade de permissões.

Uma Release do GitHub pode ser marcada como `Latest`, manualmente ou mediante configuração explícita no comando de
publicação. O YAML atual passa `--prerelease`, mas não passa `--latest`. Em `2026-12-30`, `debug-4-2` estava marcada como
`Latest` e não como pré-lançamento no GitHub. Esse estado observado não demonstra que o workflow tenha definido a marca
automaticamente e difere da opção de pré-lançamento presente no YAML.

### `Android CI` — `.github/workflows/android.yml`

É um fluxo distinto do workflow de debug: em tags `v*` que correspondem a `launcher_version_name`, compila as arquiteturas
para release, disponibiliza os APKs e publica `SHA256SUMS.txt` numa Release. A publicação usa `contents: write`. Não se deve
confundir a Release de teste ARM64 do workflow `Debug APK` com uma Release de versão para todas as arquiteturas.
