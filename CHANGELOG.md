# Histórico de alterações

Este arquivo registra as alterações recentes da branch `patch-1`. Elas ainda não representam uma nova versão numerada do
aplicativo.

## 2026-12-30 — `patch-1` (base `main` 1.0.2)

### Forge

- Corrigida a instalação do Forge `1.12.2-14.23.5.2864`: a execução gráfica podia falhar com `NullPointerException` quando
  `Agent.handleForgeButton` tentava interagir com um botão sem texto e o perfil do Forge não era gravado.
- `ForgeSource.kt` seleciona o modo headless para esse identificador de build. O Forge é executado com
  `--installClient "<diretório do jogo>"` por `GuiInstall.forgeHeadless()`, sem depender do agente que clica na interface do
  instalador.
- O fluxo gráfico existente continua sendo usado para as demais builds que não atendem à condição headless. As versões do
  Minecraft 1.13+ e 26.x já usam essa forma de instalação no código.

### Forge + OptiFine

- O OptiFine escolhido é baixado antes do Forge e registrado como pendente. Depois que o instalador do Forge cria o JSON da
  versão, o arquivo do OptiFine é colocado na pasta `mods` dessa versão isolada.
- O modo headless altera como o instalador do Forge é iniciado; ele não substitui nem remove o mecanismo de aplicação
  pendente do OptiFine.
- O usuário relatou testes manuais bem-sucedidos no Motorola moto g34 5G tanto com Forge `1.12.2-14.23.5.2864` sozinho
  quanto com Forge + OptiFine. São resultados manuais relatados, não testes automatizados ou executados pelo Actions.

### Compilação e distribuição

- O workflow **Debug APK** compila `all`, `arm64`, `arm`, `x86_64` e `x86`, e envia cada APK como artefato de Actions com
  retenção de 14 dias.
- O job `release-arm64`, dependente de `debug`, baixa o artefato ARM64, publica o APK com o nome
  `BrasilLauncher-debug-arm64.apk` e cria uma Release com tag `debug-<run number>-<attempt>`.
- A configuração `concurrency` com `cancel-in-progress: true` foi removida do workflow de debug. Antes, uma nova execução na
  mesma ref podia cancelar uma execução anterior; agora execuções independentes não são canceladas por esse grupo.
- O workflow `android.yml` continua separado: para tags `v*`, compila as arquiteturas, gera `SHA256SUMS.txt` e publica uma
  Release de versão.

### Evidências e limitações

- Em `2026-12-30`, a run 4, attempt 2 (`52785421132`, commit `5f2d964`, criada às 15:53:26 UTC) concluiu com sucesso os
  cinco jobs da matriz e `release-arm64` (run atualizada às 16:04:15 UTC). Isso comprova a compilação e publicação pelo
  Actions, não a instalação em aparelhos.
- Em `2026-12-30`, a run 3, attempt 2 (`52780912737`, criada às 15:28:26 UTC), compilou os cinco alvos, mas
  `release-arm64` falhou às 15:54:45 UTC com HTTP 403 (`Resource not accessible by integration`). Não foi warning nem falha
  de compilação.
- O comentário de `ForgeSource.kt` registra a build `1.12.2-14.23.5.2864` como verificada com `--installClient`. O código
  também registra testes do fluxo headless em versões 1.20.1 a 26.3, inclusive Java 8. O relato manual informado identifica
  o Motorola moto g34 5G, mas não inclui versão do Android, Java, versão do OptiFine, procedimento nem logs para reprodução
  independente.
- Não há evidência nesta alteração de testes automatizados de unidade/instrumentação. O workflow `Debug APK` realiza builds,
  não testes de instalação do Forge nem testes em dispositivos.
- O workflow atual pede que a Release seja criada como pré-lançamento (`--prerelease`) e não passa `--latest`. A Release
  `debug-4-2`, publicada em `2026-12-30`, foi observada no GitHub como `Latest` e não marcada como pré-lançamento; esse estado
  observado não demonstra que o workflow o tenha definido automaticamente.

Para o estado atual, pendências e distinção entre o workflow de debug e o de versão, consulte
[`documentation/PROJECT_STATUS.md`](documentation/PROJECT_STATUS.md) e
[`documentation/ARCHITECTURE.md`](documentation/ARCHITECTURE.md).
