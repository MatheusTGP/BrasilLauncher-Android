# Status do projeto

## Alterações recentes na `patch-1`

- A build Forge `1.12.2-14.23.5.2864` agora usa `--installClient` pelo caminho headless para contornar o `NullPointerException`
  no clique automatizado de botão sem texto.
- A seleção conserva o fluxo gráfico para builds não selecionadas para headless. Forge + OptiFine mantém o OptiFine pendente
  até a versão Forge existir e o aplica na pasta `mods` da instância isolada.
- O workflow `Debug APK` compila cinco alvos (`all`, `arm64`, `arm`, `x86_64`, `x86`) e publica um artefato para cada.
  `release-arm64` baixa o artefato ARM64 e publica `BrasilLauncher-debug-arm64.apk`.
- A remoção de `concurrency` permite que execuções na mesma ref não se cancelem por essa regra.

## Evidência de validação

- Em `2026-12-30`, Actions run 4, attempt 2 (`52785421132`, commit `5f2d964`, criada às 15:53:26 UTC) concluiu com sucesso
  `debug (all)`, `debug (arm64)`, `debug (arm)`, `debug (x86_64)`, `debug (x86)` e `release-arm64`; a run terminou às
  16:04:15 UTC.
- Em `2026-12-30`, run 3, attempt 2 (`52780912737`, criada às 15:28:26 UTC), os cinco builds passaram, mas
  `release-arm64` falhou às 15:54:45 UTC com HTTP 403 por acesso negado à integração. Não foi falha de compilação nem warning.
- O usuário relatou testes manuais bem-sucedidos no Motorola moto g34 5G para Forge `1.12.2-14.23.5.2864` sozinho e para
  Forge + OptiFine. São relatos de teste manual, não resultados automatizados nem de Actions. Não foram informados Android,
  Java, build do OptiFine, procedimento ou logs para reprodução independente.
- A Release `debug-4-2` foi consultada no GitHub e contém `BrasilLauncher-debug-arm64.apk`; estava marcada como `Latest` e
  não como pré-lançamento em `2026-12-30`. O YAML passa `--prerelease` e não passa `--latest`; o estado observado não prova
  que o workflow tenha definido automaticamente a marca `Latest`.
- `ForgeSource.kt` registra verificação de `1.12.2-14.23.5.2864` com `--installClient` e também registra que o headless foi
  testado de 1.20.1 a 26.3, inclusive em Java 8. Essa anotação no código é distinta dos relatos manuais acima e não especifica
  aparelho ou procedimento.
- Não há evidência de testes automatizados de unidade ou instrumentação executados nesta atualização. O workflow de debug
  compila e publica artefatos; ele não instala APKs em aparelhos.

## Limitações conhecidas

- A instalação real em dispositivos Android, por arquitetura, não é validada pelo build matrix. Não se pode concluir que
  todas as arquiteturas foram instaladas ou testadas.
- Há relato manual de sucesso para Forge sozinho e Forge + OptiFine no Motorola moto g34 5G; faltam detalhes técnicos e
  registros reproduzíveis. Nenhum desses relatos equivale a teste automatizado.
- A Release automática do workflow `Debug APK` inclui apenas o APK ARM64; os APKs das cinco variantes ficam nos artefatos da
  execução. A Release de versão de `Android CI` é outro fluxo, acionado por tags `v*`.
- O código do workflow de debug não marca explicitamente uma Release como `Latest`; há divergência entre o sinalizador
  `--prerelease` no YAML e o estado observado de `debug-4-2`.

## Documentação relacionada

- [Histórico recente](../CHANGELOG.md)
- [Arquitetura e workflows](ARCHITECTURE.md)
- [Pendências](TODO.md)
