# Auditoria geral — 11/12/2026

## Diagnóstico

A revisão encontrou falhas concretas de integridade de dados, ownership de recursos, validação de rede, atualização e navegação. Elas exigiam correção mesmo com os testes anteriores aprovados. Não há evidência para declarar o aplicativo perfeito ou a TCL fluida em todos os núcleos: esta rodada é uma auditoria de código e testes automatizados, sem gameplay ou medição na TV.

O usuário solicitou um checkpoint público antes de começar. Foi publicado **1.17.27/código 279**, commit `3dfd80798c627c464b1464b9e987f4a2e2b59964`, com APKs ARMv7/ARM64 e fontes correspondentes. A auditoria começou depois da publicação. O trabalho preexistente foi preservado e a integração N64 experimental foi verificada sem promovê-la a padrão. As correções desta auditoria pertencem à versão seguinte, **1.17.28/código 280**.

Trabalharam seis especialistas reais e o coordenador: armazenamento; navegação; rede; catálogo/capas; runtime/áudio; revisão independente/release. As alterações foram compiladas em checkout isolado, com revisão cruzada dos caminhos de dados e recursos. Não foi criada uma equipe fictícia nem se atribuiu controle físico a testes de código.

## Achados corrigidos por área

| Área | Defeito e efeito | Correção |
| --- | --- | --- |
| Scanner | Cursor SAF incompleto/com erro podia parecer pasta vazia | Rejeitar listagem incompleta antes de limpar biblioteca; cancelamento e identificação de diretórios visitados |
| Scanner | Fila de diretórios removia o primeiro item em estrutura inadequada e podia revisitar ciclos | ArrayDeque e conjunto de IDs visitados |
| Download | HTTP parcial ou HTML podia ser publicado como jogo | Recusa de resposta parcial/Content-Range e MIME HTML/XHTML; validação de nome |
| Download | Corridas de cancelamento/conexão e exclusão sem identidade suficiente | Ownership da conexão e exclusão restrita ao documento conhecido, sem aceitar diretório |
| Cache ROM | Falha de cópia/extrator podia destruir a versão final anterior | Temporário e publicação por rename; entrada ZIP exata; limpeza só do temporário |
| Migração | Pastas sobrepostas e falha durante cópia podiam danificar cache | Rejeição de sobreposição e cópia atômica; ignorar `.part` |
| Arquivos virtuais | Falha numa faixa posterior ou preparação de saves deixava descritores abertos | Fechamento das faixas já abertas e ownership pendente no loader |
| Saves | Erro de leitura era tratado como ausência; backup AtomicFile não participava de todos os caminhos | Recuperação `.bak`, falha explícita, slots/timestamps coerentes e nenhum reset silencioso de SRAM |
| Saída | Confirmação de sucesso ocorria antes de confirmar a gravação | Aguardar ack IO; falha preserva sessão e permite nova tentativa |
| Background | Captura enfileirada em IO podia acessar core após retomar/destruir | Captura admitida na GL imediatamente; destruição ordenada na mesma fila |
| Serviço | Fila cheia podia descartar sentinela de término | Fechar canal e drenar tarefas aceitas, com confirmação/falha por tarefa |
| Diretórios | Armazenamento externo nulo podia virar caminho relativo | Exigir raiz/diretório válido; menu mostra indisponibilidade |
| Entrada externa | Intent exportado com URI malformada podia derrubar o app | Parser restrito e erro controlado, preservando cancelamento |
| Atualização | Downloads concorrentes e limpeza de APK ainda em uso pelo instalador | Exclusão no processo, retenção de 24h, UUID/`.part`, limites de espaço/tamanho e validação antes da publicação |
| Capas | URI explícita desconhecida podia receber a capa local de outro documento com nome parecido | Identidade explícita não usa fallback por nome |
| Capas | Cache confundia arquivos do usuário com arquivos gerenciados e duplicatas do provider | Reconhecimento de chaves/extensões próprias; duplicata mais recente vence sem remover arte alheia |
| Biblioteca Web | Mesmo nome em outro console podia marcar jogo como baixado | Fallback restrito ao sistema selecionado |
| Fila Web | Progresso final registrava download antes de receber URI definitiva; histórico podia remover item ativo | Registro só com resultado autoritativo e expurgo só de entradas terminais |
| Kaillera | `start()` repetido podia iniciar mais de um login/socket | Admissão idempotente |
| Multiplayer | Sockets pendentes em connect/handshake/relay/transferência escapavam do encerramento | Registro antes do trabalho assíncrono, `finally` e fechamento das corridas de publicação |
| Multiplayer | Contêiner de estado malformado podia cair como estado bruto ou usar tamanho inválido | Parser estrito, limites unsigned/Long, validação de MEM/END/alinhamento e tamanho descomprimido |
| Controle | Confirmação/retorno aceitava Up sem Down correspondente ou estado persistia após perder foco | Down/Up pareados por downTime e limpeza por foco/lifecycle |
| Controle | Biblioteca vazia pronta não recuperava foco; reset podia focar ação errada | Prontidão no efeito de foco e alvo de reset corrigido |
| WebView | Guarda de origem não cobria overload antigo na API23 | Mesma política nos dois overloads |

Os achados de saída/captura/encerramento encontrados pela última revisão e a implementação correspondente estão documentados em `AUDIT-RUNTIME-AUDIO-REVIEW-2026-12-11.md`. A confirmação de saída deve depender da confirmação da escrita; tarefas IO não devem capturar diretamente o core após mudança de lifecycle; encerramento não pode depender de uma sentinela descartável em canal cheio.

## Preservação do comportamento

Não foram redesenhadas artes, ícones, temas, malhas ou a Locadora. Permanecem os cinco perfis, seleção automática, overrides de jogo/sistema/core, molduras independentes, giro das mídias em todos os perfis e relógio GL nativo. Defaults e saves não foram migrados. O direcional/analógico esquerdo continua restrito à grade no modo TV; ações seguem os atalhos existentes. O minSdk 23 e os quatro ABIs suportados pelo projeto não foram elevados; os APKs publicados são separados em ARM32 e ARM64.

## Evidências

**310 testes JVM passaram** (223 app, 86 shared, 1 metadata), sem falhas/erros/skips. **15 scripts JS passaram**, com 102 subtestes, 13 checagens customizadas e dois cenários completos. **Lint: zero erros, 50 avisos e três informações.** Os números finais de pacote, assinatura, ABIs, hashes de núcleos/licenças e assets estão em `RELEASE-1.17.28.md` e no `validation-summary.json` da release. Os relatórios especializados registram arquivos, cenários e limites; não se contam asserts internos como testes separados.

- `AUDIT-STORAGE-2026-12-11.md`
- `AUDIT-NAVIGATION-2026-12-11.md`
- `AUDIT-NETWORK-2026-12-11.md`
- `AUDIT-MEDIA-CATALOG-2026-12-11.md`
- `AUDIT-RUNTIME-UPDATER-2026-12-11.md`
- `AUDIT-RUNTIME-AUDIO-REVIEW-2026-12-11.md`
- `AUDIT-INDEPENDENT-2026-12-11.md`

## Limites e trabalho que ainda depende de execução real

A TCL não respondeu às sondagens TCP de duas portas no endereço histórico, e o celular não estava no ADB. Somente o Quest 2 apareceu e foi preservado. Não houve instalação, download/exclusão de ROM, alteração de preferências/saves do usuário, áudio ouvido, controle físico, teste de imagem na TCL ou sessão multiplayer entre equipamentos. Loopback e DOM simulados não substituem esses testes.

A inicialização excepcional de 99,5 s continua sem reprodução/diagnóstico em execução. Não há medição nova de jank, FPS emulado, underrun ou latência de áudio; as correções de filas, cópia e recursos não autorizam prometer ganho sustentado de emulação. Rede externa nunca pode ter garantia de não cair. Downloads continuam pertencendo à Activity, e não a uma fila persistente após morte do processo. Não foi feita migração arriscada das chaves legadas de save por nome; colisões entre ROMs distintas merecem projeto de compatibilidade separado. Cancelamento do chamador não interrompe necessariamente uma operação JNI não interrompível. Essas limitações não foram escondidas por troca de núcleo, redução global de qualidade ou aumento de timeout.

Os avisos lint são triados, não suprimidos para aparentar ausência de problemas: incluem ícone opaco aprovado pelo usuário, duplicatas de arte intencionais, commits necessários à persistência, recomendações de API/estilo e espaço utilizável. `usableSpace` preserva compatibilidade API23 e fornece uma estimativa conservadora; não aloca/remove cache do sistema por conta própria.
