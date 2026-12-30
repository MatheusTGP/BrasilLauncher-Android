# Pendências conhecidas

## Registro de testes manuais

- Completar o registro dos testes manuais relatados como bem-sucedidos no Motorola moto g34 5G (Forge
  `1.12.2-14.23.5.2864` sozinho e Forge + OptiFine) com versão do Android, Java, build do OptiFine, procedimento e logs.
- Validar manualmente em dispositivos as arquiteturas compiladas; os builds de Actions não comprovam instalação ou execução no aparelho.
- Definir se a Release do workflow `Debug APK` deve continuar sendo pré-lançamento ou se deve receber configuração explícita para `Latest`.

## Itens já listados no README

- Mostrar o nome ao lado dos ícones dos loaders na instalação de mods.
- Traduzir as telas novas para todos os idiomas; hoje o README informa português e inglês.
- Estabilizar o LabyMod experimental em versões antigas.
- Avançar o motor experimental "Minecraft em Rust".

## Distribuição

- O workflow `Debug APK` publica uma Release de teste somente para ARM64; os demais APKs são artefatos de execução com retenção de 14 dias.
- O workflow `Android CI` publica builds de versão em tags `v*`; a existência do fluxo no código não comprova que uma versão de produção recente tenha sido publicada.
