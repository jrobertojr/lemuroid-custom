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

196 testes JVM (154 app, 42 shared) e 79 verificações JavaScript aprovados. Lint sem erros, 46 avisos e uma informação. Build, pacote, ABI e assinatura dos APKs ARM64/ARMv7 são verificados nos artefatos de release. Fixtures de navegador usam armazenamento, biblioteca e respostas de fontes simulados; não comprovam download real nem controle físico. Nenhuma ROM foi baixada ou excluída. TV indisponível e celular ausente do ADB nesta etapa; o outro dispositivo USB não foi alterado.

## Isolamento

Implementado a partir de `d58ae2a` em `codex/repository-filter`, worktree `C:/Temp/lemuroid-repository-filter-20261203`. A árvore original apresentava 67 arquivos alterados de outro trabalho, inclusive nos mesmos arquivos. Após confirmação do usuário de que esse trabalho havia terminado, foram registrados no checkpoint `f8a931f` e integrados à implementação `a8a9c36`; nenhum foi descartado. Conflitos de catálogo, gamepad e vistas foram conciliados, preservando otimizações e filtros novos.

No navegador: TV 1280×720 preservou cinco colunas/dez cards inteiros; TV compacta 960×432 manteve quatro colunas, filtros e rodapé dentro da tela; mobile390×844 sem overflow horizontal. Ciclo por R Todos/CSO/PSN, retorno por console, seletor touch e bloqueio de fila restrita conferidos com fixture. Ações de busca respeitam o repositório geral, sem oferecer fontes incompatíveis com o filtro ativo.

## Revisão da integração do trabalho paralelo

Foram preservados caches de busca/imagens/biblioteca, consultas Room em lotes, buffers e fechamento de streams, reuso de cliente HTTP com cancelamento por proprietário, decodificação de arte fora da UI, VBOs e política do relógio GL. Isso não comprova ganho de FPS em dispositivo. Nenhuma arte foi gerada ou substituída.

A revisão identificou problemas corrigidos antes da publicação: cache de BIOS não deve memorizar tentativa incompleta de SAF/USB; uma escrita de download precisa manter atômicas a escrita física e a redução da reserva quando outra transferência consulta espaço; WorkManager e a política de depuração precisam estar inicializados antes de Activities/observadores, embora o agendamento de tarefas do processo principal possa continuar adiado. A proteção da escrita recebeu um caso concorrente de volume100MiB (acima do limiar de64MiB), preservando consultas periódicas de espaço.

A coalescência de scans usa consulta seguida de enqueue e pode ainda enfileirar mais de um scan sob chamadas concorrentes; não há evidência de perda de dados, mas a promessa de exatamente um pendente não é demonstrada. Não foi feita medição comparativa de inicialização, memória ou gameplay do trabalho externo nesta etapa.

A inicialização do catálogo no Android aguarda a ponte nativa e recarrega as preferências injetadas antes de consultar configurações/fontes. Um watchdog de30s informa falha sem inicializar com configuração Web alternativa. Cinco grupos novos cobrem seis cenários: Web, ponte já pronta, atraso, evento prematuro, timeout e ordem das consultas; listeners e temporizador são removidos. Este ajuste foi validado em Node e compilação, sem aparelho Android disponível.
