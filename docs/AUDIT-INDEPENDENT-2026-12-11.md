# Revisão independente da auditoria — 11/12/2026

Base examinada: HEAD `3dfd807`, checkpoint 1.17.27, e alterações locais da auditoria. Revisor separado dos autores das correções. A revisão de produção foi somente leitura; este relatório é o único arquivo criado pelo revisor. Não foram executados Gradle, instalação, acesso a aparelhos, ROMs ou salas públicas nesta revisão.

## Achados e tratamento

1. **Atualizador com textos duplamente codificados.** O diff de `GitHubReleaseUpdater.kt` introduzia caracteres como `compatÃ­vel` em mensagens visíveis. Comunicado ao coordenador; a nova leitura UTF-8 confirmou a retirada desses textos corrompidos. Não era defeito da release publicada, mas regressão local identificada antes do build final.
2. **Intent externo malformado derrubava o processo principal.** `ExternalGameLauncherActivity` fazia indexação, `toInt()` e `!!` fora do tratamento de falha, embora exportada. A correção atual usa `externalGameId`, parser que valida esquema, host, estrutura do caminho e ID positivo, e apresenta erro controlado. Cancelamento também é propagado. Correção conferida por leitura; resultados dos testes ficam no relatório do coordenador.
3. **ROM virtual aberta antes de falha de leitura dos saves.** A mudança para propagar erros de saves precisava proteger os descritores já abertos pelo loader. O coordenador moveu a abertura da ROM para depois de saves/opções/diretórios, adicionou ownership pendente e fechamento em `finally` e preservou `CancellationException`. Correção conferida no diff, sem teste nativo nesta revisão.
4. **Guarda WebView incompleta no Android API23.** O overload com `WebResourceRequest` não cobre a chamada legada dessa API. O autor da navegação acrescentou o overload com String; ambos agora aplicam a política de origem. A ausência anterior foi comprovada no código, sem alegação de exploração pela UI. A nova proteção foi conferida por leitura.

## Segunda rodada: rede e controle

Revisados `KailleraProtocol`, `MultiplayerNetplaySession`, `NetplayCompression`, `BoundedConnectionShutdown`, `ControllerKeyInput`, `TVThemedFrontend`, `MainTVActivity`, diálogos de opções de núcleo e de perfis e fallback de `TVBaseSettingsActivity`.

- O início único do chat Kaillera e o ownership local dos sockets impedem um trabalho de fechar o socket de outro. As verificações posteriores à publicação cobrem fechamento concorrente durante DNS/criação; o `finally` continua responsável pelo recurso local.
- Sockets pendentes de handshake/relay/transferência são registrados antes da execução assíncrona e conhecidos por `close()`. A transferência para `peers` é acompanhada de verificação de encerramento. O encerramento dos jogadores admitidos usa watchdog separado do escritor/monitor bloqueável.
- O parser de estado reconhecido como NETPLAY não retorna contêiner inválido como estado bruto; comprimentos unsigned e alinhamento usam Long e limites do trecho restante. Descompressão e tamanho declarado são validados antes da restauração nativa. Estados brutos continuam separados do contêiner reconhecido.
- Confirmações e retorno verificam Down/Up e `downTime`; foco/lifecycle limpam o tracker compartilhado. O root TV deixa ações de confirmação de filhos focados seguirem para os próprios filhos. A solicitação de foco após carregamento inclui explicitamente a prontidão da biblioteca, inclusive quando o primeiro resultado é vazio.

Não identifiquei nova regressão concreta nesses diffs da segunda rodada. Isso não equivale a aprovação física de controle, interoperabilidade de emuladores ou rede sustentada.

## Rodada final de runtime

Após os achados R1/R2/R3 da revisão de runtime, conferidos os diffs finais de `GameService`, `GameTaskQueue`, `BaseGameScreenViewModel`, `GameViewModelRetroGameView`, `GameViewModelSaves` e `GameCoreTaskGate`, mais os nove testes dos dois helpers. A saída aguarda o Deferred da escrita antes de anunciar sucesso; erro de escrita alcança o chamador. Encerrar fecha o canal e drena escritas aceitas, sem depender de espaço para uma sentinela. Capturas em segundo plano são admitidas sincronamente na fila GL; o trabalhador IO aguarda os bytes por até 15 segundos e não executa JNI como fallback. O gate ordena operações aceitas e destruição, rejeitando novas operações depois de fechado.

O revisor conferiu independentemente por `javap -c -p` o JAR local LibretroDroid 0.14.0: `onCreate` conserva o lifecycle owner e inicializa o núcleo; o corpo de `onDestroy` chama `LibretroDroid.destroy()` e limpa o lifecycle, sem espera interna pela fila GL. Não foi identificado self-join introduzido por esse encaminhamento. Não encontrei nova regressão bloqueadora concreta nos diffs de runtime examinados.

Os testes dos helpers usam fila GL simulada e barreiras de escrita; não demonstram a entrega real de `queueEvent` depois de ON_STOP, pausa da superfície ou detach em aparelho. O timeout do serviço limita sua espera, sem comprovar que o evento GL executou nem cancelar uma chamada nativa já iniciada. Validação futura precisa cobrir Home/retomada rápida, destruição da Activity, retorno da biblioteca e erros reais de escrita em aparelho. Nenhuma medição de áudio audível ou desempenho foi realizada pelo revisor.

## Proteção de dados e inventário de segurança

Também examinados os diffs de cache/scanner/download/saves/diretórios/atualizador. Escrita temporária de ROM é publicada por rename após fechar o fluxo; falha remove o temporário. Migração recusa diretórios sobrepostos. Listagem parcial/com erro do provider aborta o scan antes de limpeza. A recuperação de saves considera `.bak`; erro de leitura deixa de ser confundido com ausência. Downloads recusam respostas parciais/HTML e nomes que contenham caminhos/caracteres de controle. Exclusão da Locadora exige documento do índice e recusa diretórios.

FileProvider permanece não exportado, com caminho restrito a `cache/updates/`. Locadora e receiver de sincronização não são exportados. O Manifest conserva somente entradas públicas previstas para launchers/deep link; o parser externo foi tratado acima. Não encontrei bypass de certificado no caminho examinado. A política de cleartext mantém exceções específicas existentes; não foi ampliada nesta revisão. Não foram introduzidas APIs posteriores ao minSdk23 nos helpers examinados.

Na conferência final de `CoverDiskCache`, o reconhecimento foi restringido às chaves SHA de 24 caracteres geradas pelo app e extensões usadas pelo cache; o sufixo de duplicata ` (n)` do provider é normalizado para a mesma chave. A indexação em ordem crescente de modificação mantém a entrada mais recente e retira a anterior do total antes de somar a substituta. Não identifiquei nova regressão concreta nesse diff. Permanece cache descartável: a revisão não comprova atomicidade de todos os providers nem integridade de imagens por conteúdo.

O atualizador final usa `.part` com nome UUID, verifica tamanho positivo/limite/espaço e pacote/código/assinatura/ABI antes do rename e só então fornece URI ao instalador. O Mutex usa `tryLock`, rejeita download concorrente no processo e libera em `finally`, inclusive em cancelamento. APKs recentes não são apagados enquanto o instalador pode estar lendo; retenção de 24 horas é explícita. O arquivo `.part` só é criado dentro da região protegida pelo cleanup, corrigindo também a possibilidade intermediária de temporário órfão antes de abrir a conexão. Não identifiquei nova falha bloqueadora nesses caminhos finais. A trava é por processo e não é uma afirmação de exclusão entre processos arbitrários; não encontrei chamada concorrente real em outro processo no escopo examinado.

## Evidência e limites

A validação JS do checkpoint, executada anteriormente pelo mesmo revisor no checkout isolado, tem logs `build/checkpoint-js-*.log` e resumo `build/checkpoint-js-summary.json`: 14 scripts exit0, 98 subtestes `node:test`, 13 checagens customizadas nomeadas e dois cenários completos de paginação. Esses resultados pertencem ao checkpoint, não comprovam execução das alterações posteriores nem comportamento nativo; usam DOM/ponte simulados e inspeção estática.

Após sincronizar a produção final congelada, o revisor repetiu individualmente todos os `tools/validation/locadora-*/test*.mjs` no checkout `C:/Temp/lemuroid-audit-1211`, com Node v24.15.0. Resultado em 11/12/2026 às 20:31 BRT: **15 scripts exit0, 102 subtestes node:test aprovados, 13 checagens customizadas nomeadas e dois cenários completos de paginação; zero falhas**. Inclui três casos novos de identidade da fila e 11 casos de biblioteca local. Logs finais `build/audit-js-*.log`; o resumo `build/checkpoint-js-summary.json` foi atualizado com timestamp/escopo final para o coletor. As contagens representam unidades distintas, sem somar chamadas internas de assert. Nenhum servidor, dispositivo, download ROM ou exclusão real foi usado.

Build, testes JVM, lint e integração final desta auditoria são responsabilidade do coordenador e devem ser documentados com seus resultados reais. Não houve teste físico, áudio ouvido, gameplay, teste SAF em provider real ou estabilidade prolongada entre equipamentos. Hashes, análise estática e fixtures não justificam afirmar sistema perfeito, FPS sustentado ou conexão infalível.

Uma rodada adicional em 11/12 às 20:38 BRT repetiu os mesmos 15 scripts após copiar todos os 51 assets do workspace principal byte a byte. Quatro arquivos tinham somente diferenças de fim de linha entre checkouts; nenhuma diferença semântica. O resumo final registra SHA256 dos 51 arquivos e mantém 102 subtestes, 13 checagens e dois cenários aprovados.
