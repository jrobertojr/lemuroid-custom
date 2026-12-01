# Release 1.17.7 — 01/12/2026

- Pacote `com.swordfish.lemuroid.debug`, versão `1.17.7-DEBUG`, código 259.
- APKs ARM64 e ARMv7 separados; mesma assinatura das instalações existentes.
- Base isolada: commit 40496b338487dd3bc5bf4e3abd63ad4415407a6f (1.17.6). Alterações locais de multiplayer ainda em andamento foram preservadas fora desta nova implementação.
- [Release pública](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.7).

## Mudanças

Inclui armazenamento fixo da Locadora, verificação de espaço no destino SAF e Biblioteca unificada com Jogar da versão 1.17.6. Corrige compatibilidade API 23 do armazenamento e limpeza de registros reinseridos por scans anteriores à exclusão. Consulta SQL por URI e limite de data preserva uma indexação posterior do mesmo arquivo. Indicador acompanha o jogo aberto em detalhes e usa rótulos compactos em telas pequenas.

Detalhes, comportamento e limitações em [STORAGE-LIBRARY-2026-12-01.md](STORAGE-LIBRARY-2026-12-01.md).

## Validação

- 181 testes JVM aprovados: 139 no aplicativo e 42 no módulo compartilhado, sem falhas, erros ou skips.
- 43 verificações JavaScript aprovadas: 35 Node test (repositórios, cache/biblioteca, concorrência e armazenamento), duas suítes de paginação e seis verificações de atalhos.
- Lint final: zero erros e 47 avisos existentes; nenhum aumento de minSdk nem supressão NewApi.
- Regressão SQLite executa o DELETE real extraído do DAO: remove URI antiga, conserva outra URI e conserva nova indexação da mesma URI após emissão atrasada.
- Testes visuais em navegador com 105 documentos simulados: paginação até 97–105 de 105, exclusão confirmada atualiza contagem para 104, espaço permanece visível em diálogo e em layouts de TV/celular. Largura 320 também conferida sem corte dos valores.
- Build ARM64 final aprovado; build ARMv7 e conferência dos anexos executados na etapa de publicação. Hashes, assinatura, versões, pacote e ABIs registrados em BUILD-INFO.json e SHA256SUMS.txt da release.

Sem instalação em celular/TV, controle físico, gameplay, download de ROM ou exclusão de arquivos reais. Dados/capacidades dos screenshots são simulados. Não afirmar comportamento validado de provedores SAF específicos sem teste no aparelho.
