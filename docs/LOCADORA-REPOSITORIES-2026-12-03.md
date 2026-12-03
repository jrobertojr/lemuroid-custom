# Repositórios e atalho da Locadora — 03/12/2026

## Comportamento

- PS1: nova fonte integrada `ia-psx-chd-usa`, rotulada **PS1 CHD USA**. Metadados de `https://archive.org/metadata/chd_psx`, somente `.chd` no prefixo exato `CHD-PSX-USA/`; caminhos normalizados sem travessia. Cache HTTP de uma hora e limite de 2 MiB.
- PSP: somente **PSP CSO** (`psp-cso-collection`) e **PSP PSN** (`PSNCollectionByGhostware`). Fontes legadas não são consultadas nem aparecem no menu; configurações antigas são conservadas. Catálogos integrados, personalizados e Buildbot deixam de contribuir jogos PSP.
- **R3** (clique no analógico direito) alterna **Todos → fonte → próxima fonte** para o console atual. Teclado **R** e botão visível na TV; seletor correspondente no celular. A escolha é mantida por console durante a sessão e compartilhada pelas duas vistas e pela busca. Não altera a configuração de fontes habilitadas.
- SELECT/View/Share/− e H continuam controlando a visibilidade de baixados separadamente. R não captura digitação em inputs/selects nem repetição; R3 não duplica o despacho da ponte nativa. Modais e menu lateral conservam seus escopos.
- Paginação 24/janela 240, carregamento progressivo, foco e scroll preservados. Identidades externas passam a incluir a fonte para não confundir cópias com o mesmo nome. `_favoriteKey` mantém a identificação antiga dos favoritos; matching da biblioteca continua por arquivo/título.

## Restrição constatada no servidor

A página solicitada (`https://archive.org/download/chd_psx/CHD-PSX-USA/`) anuncia que arquivos com cadeado não estão disponíveis para download. A consulta de metadados encontrou 2.023 registros totais e 2.000 CHD no diretório USA; os 2.000 têm `private=true`, além de `access-restricted-item=true` no item. O aplicativo mostra a restrição e interrompe a ação antes de criar uma fila. Não há autenticação implementada nem tentativa de contornar o bloqueio. A existência da listagem não comprova disponibilidade do arquivo. Se os metadados passarem a permitir acesso público, a próxima atualização do cache refletirá a alteração.

## Validação

195 testes JVM (153 app, 42 shared) e 74 verificações JavaScript aprovados. Lint sem erros, 47 avisos e uma informação já existentes. Build ARM64 aprovado; empacotamento final de assets e ARMv7 registrado nos artefatos de release. Fixtures de navegador usam armazenamento, biblioteca e respostas de fontes simulados; não comprovam download real nem controle físico. Nenhuma ROM foi baixada ou excluída. TV indisponível e celular ausente do ADB nesta etapa; o outro dispositivo USB não foi alterado.

## Isolamento

Implementado a partir de `d58ae2a` em `codex/repository-filter`, worktree `C:/Temp/lemuroid-repository-filter-20261203`. A árvore original apresentava dezenas de alterações locais de outro trabalho, inclusive nos mesmos arquivos; elas não foram descartadas nem incluídas implicitamente nesta implementação.

No navegador: TV 1280×720 preservou cinco colunas/dez cards inteiros; TV compacta 960×432 manteve quatro colunas, filtros e rodapé dentro da tela; mobile390×844 sem overflow horizontal. Ciclo por R Todos/CSO/PSN, retorno por console, seletor touch e bloqueio de fila restrita conferidos com fixture. Ações de busca respeitam o repositório geral, sem oferecer fontes incompatíveis com o filtro ativo.
