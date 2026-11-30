# Auditoria de biblioteca e indexação — 27/11/2026

Escopo: leitura estática de scanner de discos, agrupamento CUE/M3U, indexação local/SAF, worker e preferências por arquivo/sistema. Esta etapa não instalou o APK nem realizou varredura no pendrive da TV.

## Falhas corrigidas

- **Alta: limpeza destrutiva após indexação incompleta.** `LemuroidLibrary.indexLibrary` executava a limpeza no `finally`, inclusive após erro/cancelamento. Jogos ainda não visitados podiam ser retirados do banco e suas capas personalizadas removidas. A limpeza agora exige que todos os provedores terminem com sucesso. Falhas/cancelamento propagam para o worker; o worker retorna falha em vez de sucesso e conserva a semântica de cancelamento.
- **Alta: armazenamento inacessível tratado como vazio.** Listagem local nula e falha/cursor nulo do SAF eram convertidos em listas vazias. Agora interrompem a varredura, impedindo a limpeza baseada em uma coleta incompleta. Um diretório acessível realmente vazio continua sendo uma coleta válida.
- **Média: scanner confundia `InputStream.available()` com tamanho.** Isso podia impedir identificação de PSX/PSP/PBP em streams que não anunciam todos os bytes disponíveis. A busca continua limitada à janela configurada, mas lê até EOF sem depender de `available()`.
- **Média: cabeçalhos pequenos, EOF e leituras parciais.** Leitura única podia perder cabeçalhos; EOF negativo podia gerar tamanho negativo; comparação de magic numbers e extração no fim de janela podiam ultrapassar os bytes existentes. Leitura e avanço agora aceitam respostas parciais, skip zero e EOF; comparações respeitam os limites.
- **Média: serial PlayStation incompleto.** A expressão genérica podia capturar somente três dígitos em `SLUS123.45`. Serial contínuo passa a exigir cinco dígitos, mantendo o suporte aos formatos com ponto/underscore. Serial 3DS vazio/truncado deixa de ser anunciado como identificador válido.
- **Média: playlist inválida consumia discos existentes.** CUE/M3U agregavam/removiam arquivos antes de validar se todos estavam presentes; descartar o manifesto inválido depois também ocultava os discos encontrados. A validação ocorre antes da agregação. Discos existentes permanecem disponíveis se faltar outra referência.
- **Compatibilidade: sintaxe usual de playlists.** M3U aceita BOM UTF-8, comentários EXT e linhas vazias. CUE aceita diretivas FILE em outras caixas, espaços e nomes sem aspas; comentários não são confundidos com FILE. Extensões CUE/M3U são reconhecidas sem distinguir caixa.

## Preservação e limites

- Não foram alteradas chaves, precedência jogo → sistema → geral, migrações NDS, seleção de núcleos, perfis, molduras ou arquivos de save.
- Os provedores entregam lotes por diretório; a hipótese inicial de agrupamento entre pastas diferentes não se confirmou no fluxo atual.
- Referências a subpastas/playlists aninhadas continuam fora do suporte do layout atual de cache. Não são convertidas silenciosamente para outro arquivo com o mesmo nome.
- A proteção de indexação é conservadora: uma falha pode deixar entradas antigas visíveis até uma varredura completa posterior. Ela evita concluir que um jogo foi apagado quando o armazenamento não pôde ser lido.
- O worker passa a registrar falha observável pelo WorkManager; não foi criada uma nova tela de erro ou política automática de repetição.
- O scanner valida identidade/serial para metadados; isso não comprova integridade da ROM nem compatibilidade de emulação.

## Verificação preparada

`SerialScannerTest`: seis casos cobrindo imagens vazias/truncadas, reads parciais/available zero/skip zero, formatos de serial, serial incompleto no EOF, limite entre janelas e PBP curto. `PlaylistReferencesTest`: dois casos cobrindo M3U EXT/BOM e CUE com caixa/espaços/nomes sem aspas/comentários. Execução Gradle e resultado global ficam a cargo da validação integrada da auditoria. Não houve teste de perda de acesso real ao USB, reindexação de toda a biblioteca ou teste visual na TV nesta etapa.

## Segunda rodada: cache, preferências e retorno do jogo

- **Alta: colisão do cache entre arquivos com mesmo nome.** `GameCacheUtils` usava somente diretório de cache + sistema + nome. Jogos em URIs diferentes chamados `game.iso` (ou discos com `track01.bin`) podiam reutilizar o cache de outro jogo. O diretório agora inclui SHA256 da URI com o sistema, seguindo a identidade estável das preferências por jogo. O cache antigo não é importado, pois sua origem é ambígua; também não foi apagado durante esta tarefa. Isso pode exigir recópia da ROM na próxima abertura e manter temporários antigos até a limpeza habitual. Saves e estados usam seus próprios caminhos, que não foram alterados.
- **Média: saída do diretório de cache por nome de entrada.** O destino do arquivo principal e dos dados passa por verificação de caminho canônico dentro do diretório daquele jogo. Entradas com `../` que escapam do diretório são rejeitadas, enquanto entradas ZIP em subpastas continuam aceitas.
- **Média: limite de cache ignorava a pasta personalizada.** A limpeza LRU agora contabiliza a raiz interna e a raiz personalizada ativa, deduplicadas, somente em `storage-framework-games` e `local-storage-games`. Limpar todo o cache inclui esses subdiretórios na raiz personalizada ativa, sem apagar seu diretório pai. Não procura pastas personalizadas antigas desativadas.
- **Média: limpeza podia falhar quando não conseguia excluir arquivos.** O laço parava somente ao liberar todos os bytes e podia acessar uma lista já vazia se um arquivo não pudesse ser removido. Agora também termina ao esgotar candidatos e registra o espaço não liberado. Arquivo que desaparece entre listagem e consulta de último acesso não interrompe mais a ordenação.
- **Média: retorno do jogo com extras ausentes derrubava a biblioteca.** `GameLaunchTaskHandler` usava `!!` na mensagem de erro e cast obrigatório do jogo em retorno de sucesso. Mensagem ausente/vazia agora recebe a mensagem genérica existente; sucesso sem `Game` válido registra aviso e conserva o histórico anterior. Retornos válidos mantêm o pipeline habitual de atualização do histórico, revisão e trabalhos em segundo plano.

Revisados `CoresSelection`, `GamePreferencesManager`, `CoreVariablesManager`, `PerformanceProfileManager` e telas de configurações relacionadas. Não foi identificada nesta leitura uma mudança necessária nos defaults nem nas precedências documentadas; foram preservados os critérios de seleção automática, a exceção de migração DeSmuME, escolhas por jogo/sistema e prioridade das variáveis manuais do core. Não se afirma cobertura integral de todos os diálogos ou cenários de falha de persistência.

`GameCacheUtilsTest` acrescenta quatro testes: isolamento de URI/sistema/namespace, caracteres de URI reduzidos ao hash, rejeição de caminho que escapa do cache e aceitação de entrada em subpasta. São 12 testes novos no escopo desta subauditoria. Não foi executada exclusão de cache real ou troca de pasta na TV. `git diff --check` passou após ambas as rodadas; execução Gradle permanece centralizada na validação principal.

## Apoio à validação final: teste Kaillera

A execução integrada encontrou falha no teste UDP `kailleraUdpLoopbackHandshakeSelfJoinIgnoredStartGameCacheAndDropReleasesKeys`: o segundo pacote não liberava A. A leitura identificou que o teste nunca notificava nenhum quadro do emulador. O runtime já conserva cada DOWN recebido até `onEmulatorFrameRendered`, para que pulsos DOWN/UP entre quadros não desapareçam antes de serem amostrados. Sem quadro, a retenção de A era o comportamento esperado.

O teste passa a simular um quadro após confirmar cada DOWN das etapas de dados/cache. Todos os asserts e timeouts anteriores foram mantidos; nenhuma lógica de produção foi modificada para acomodá-lo. Um teste determinístico adicional cobre DOWN/UP entre quadros: exige que o DOWN permaneça antes do quadro, que o UP seja emitido na fronteira do quadro e que quadros seguintes não dupliquem a liberação. O rerun final permanece centralizado no agente principal.

## Apoio ao lint final: compatibilidade Android 6 / API 23

O lint integrado apontou uso de APIs posteriores à versão mínima em `MultiplayerRomSyncManager` e `PpssppAdhocDirectoryClient`. A criação de conjuntos de aliases usa agora `Collections.newSetFromMap(ConcurrentHashMap)` e instalação atômica via `ConcurrentHashMap.putIfAbsent`, retornando sempre o conjunto vencedor para não perder gravações concorrentes. O mapa de relays PPSSPP é local à coroutine e usa `containsKey` seguido de inserção comum, preservando entradas existentes. O tamanho HTTP passa a ser lido do cabeçalho `Content-Length` como `Long`, sem conversão intermediária para `Int`; cabeçalho ausente, inválido, negativo ou fora de alcance é tratado como tamanho desconhecido. Não houve supressão de NewApi nem dependência adicionada. Compilação/lint são executados pelo agente principal.

O warning `Recycle` em `LanDiscoveryHelper.serveRomTcpConnection` foi inspecionado separadamente: o stream aberto na lambda é transferido no par retornado para `serveStreamTcpConnection`. Ambos os ramos que invocam a lambda (VGR1 e HTTP GET) usam `stream.use`, inclusive se escrita/leitura falhar; o `finally` externo fecha o socket. O aviso é uma limitação da análise através dessa transferência de propriedade, não um vazamento confirmado. Nenhum código de produção foi alterado nem supressão adicionada para esse aviso. Esse fluxo serve HTTP pelo socket e não utiliza `HttpURLConnection`.

## Resultado da integração centralizada

A execução final passou: build ARMv7, 80 testes JVM, 8 testes Node e lint sem erros (45 avisos triados). O resultado se refere ao conjunto integrado, incluindo esta frente; não equivale a teste visual, áudio audível ou gameplay na TV. Detalhes e evidências em [AUDIT-SYSTEM-2026-11-27.md](AUDIT-SYSTEM-2026-11-27.md).
