# Revisão independente de runtime, áudio e renderização — 11/12/2026

Rodada inicial somente de leitura dos fontes, seguida por autorização do agente principal para implementar R1/R2/R3. Nenhuma instalação, alteração de preferências, execução de ROM, teste de controle físico ou Gradle foi realizado por este agente. A execução dos testes novos fica com a validação central.

Referência de hardware: `docs/TV-HARDWARE.md`, incluindo Android 12, processo ARM de 32 bits, aproximadamente 2 GB de RAM e interface Android com override 1080p. Não foi possível medir latência, áudio audível, velocidade emulada, FPS, temperatura ou ganho de fluidez nesta rodada.

## Achados priorizados

### R1 — P1: saída informa sucesso antes de confirmar a escrita do salvamento

**Trajeto comprovado no código examinado:** `BaseGameScreenViewModel.requestFinish()` captura SRAM/estado, chama `GameService.scheduleIfRunning { saves.writeSaveSnapshot(snapshot) }` e, quando a tarefa foi aceita, solicita imediatamente `requestSuccessfulFinish()`. Aceitação no canal não significa escrita concluída. `GameService.awaitTermination()` envolve a tarefa em `runCatching`, registra qualquer erro e continua até o pedido de terminar o processo.

**Consequência:** falha de armazenamento após a captura pode retornar à biblioteca e encerrar o processo, perdendo a oportunidade de tentar novamente a gravação com a sessão viva. O ramo de tratamento que restaura áudio e `finishRequested` não recebe a exceção da tarefa agendada. AtomicFile protege o arquivo anterior, mas não torna persistido o progresso atual. Essa limitação de gravação em segundo plano já aparecia parcialmente na auditoria de 27/11; não deve ser apresentada como erro inédito de toda a implementação.

**Proposta pequena:** preservar serialização fora da Main e a fila ordenada, porém retornar uma confirmação de conclusão/erro da tarefa (`CompletableDeferred` ou equivalente). A saída aguarda a confirmação suspendendo a coroutine; somente depois solicita sucesso. Em erro, permanece na partida, restaura o áudio anterior e informa falha. A confirmação deve distinguir tarefa recusada, cancelada e concluída; o serviço não pode engolir a falha que o chamador aguarda.

**Teste indicado:** escritor controlado por barreira: antes de liberar a escrita, não há sucesso de saída; depois de falha simulada, sessão e áudio são restaurados; depois de sucesso, saída ocorre uma única vez. Cobrir fallback quando o serviço não está rodando.

### R2 — P1: captura de salvamento em segundo plano é executada diretamente no trabalhador IO

**Trajeto comprovado:** `BaseGameActivity.onStop()` chama `requestBackgroundSave()`, que agenda a própria captura no `GameService`. O serviço executa tarefas em `Dispatchers.IO`. `captureSaveSnapshot(false)` termina em `serializeSRAM(false)` e `serializeState(false)`; não há vínculo com a geração da sessão ou exclusão mútua com a retomada/destruição da emulação nesse caminho.

Conferência independente do artefato local **LibretroDroid 0.14.0**, por `javap -c -p` no JAR em cache: `GLRetroView.runOnEmulationThread(false, block)` chama `block` diretamente. O modo `true`, fora de uma thread cujo nome começa por `GLThread`, usa `queueEvent` e aguarda `CountDownLatch` por `KtUtils.awaitUninterruptibly`, sem timeout nessa função.

**Trajeto de risco:** a captura pode começar enquanto o app está parado, mas continuar ou começar após uma retomada rápida; a fila também pode estar ocupada com uma tarefa anterior. Nesse caso acessa o core no trabalhador enquanto o GL volta a executar. Outra janela é a destruição do core enquanto uma tarefa previamente enfileirada ainda referencia a view. A existência da janela é verificável no código; corrupção, crash nativo ou travamento não foram reproduzidos nesta revisão.

**Proposta:** capturar bytes em ponto coordenado com a pausa/GL e deixar a fila IO gravar apenas bytes imutáveis. Também validar geração da sessão e impedir uma captura atrasada depois da destruição. Não corrigir apenas trocando `false` por `true`: esperar pela GL depois que a superfície parou pode bloquear indefinidamente pelo comportamento confirmado da dependência. Uma solução exige uma fronteira explícita antes da pausa ou uma política de acesso serial ao core e de encerramento.

**Teste indicado:** barreira que atrasa a fila, sequência parar/retomar/destruir, verificação de thread e de geração, nenhuma chamada ao core depois de destruir e nenhuma captura concorrente com avanço de frame. Teste nativo futuro deve incluir retorno rápido Home → app e partida → biblioteca.

### R3 — P2: pedido de terminar pode ser descartado quando o canal está cheio

**Trajeto comprovado:** `GameService.tasks` é `Channel.BUFFERED`; `requestTermination()` usa `trySend(GameProcessTask(terminate = true))`, registra `isSuccess` e não trata recusa. `awaitTermination()` só retorna quando recebe essa sentinela. Não há coalescência dos pedidos de background save.

**Consequência condicional:** se a fila estiver cheia quando o pedido chegar, o serviço pode consumir o restante e continuar aguardando tarefas, mantendo o processo e o bloqueio de jogo vivos. Não foi reproduzida saturação em aparelho; o comportamento de recusa está explícito no fluxo de controle.

**Proposta:** garantir entrega ordenada do encerramento sem bloquear a Main (envio suspensivo dentro de um escopo apropriado ou fila com fechamento/encerramento explícito), impedir novas admissões após encerrar e coalescer capturas em background. É necessário preservar as escritas já aceitas antes de terminar; não usar cancelamento geral que as descarte.

**Teste indicado:** bloquear o consumidor, preencher a capacidade, pedir encerramento, liberar consumidor e exigir conclusão após as tarefas previamente aceitas. Cobrir pedido repetido e tentativa de admitir tarefa depois do encerramento.

## Pontos conferidos que devem ser preservados

- `Hardware3DRenderer` mantém uma cópia limitada da capa, protege upload/substituição por `stateLock` e recicla a cópia no release. A recriação EGL marca os dados para novo upload. Não foi identificado motivo para remover essa retenção necessária ou alterar malhas/arte aprovadas.
- `Game3DObject.OpenGLHardwareShowcase` usa `spinning = true` e `animateInPerformance = true`: a mídia selecionada continua girando nos cinco perfis. Os limites do relógio são solicitações de renderização, não FPS medidos.
- `ThreeDFrameClock` usa Choreographer nativo, é suspenso fora de RESUMED e remove callbacks no dispose. `Bind3DSurfaceLifecycle` captura a superfície daquela instância, preservando a correção de não pausar uma view substituta.
- Os `setSpinning(!profile.isPerformance)` de `Console3DRenderer` pertencem aos consoles/cenários, não ao cartucho/CD selecionado de `Hardware3DRenderer`. Não devem ser tratados automaticamente como descumprimento da regra de giro das mídias.
- `GameSurfaceBudget` limita apenas MAX_PERFORMANCE e allowlist de cores 2D de software. NDS, PS1, N64, Arcade e DOS continuam excluídos; não ampliar a lista sem validação específica. A política não altera resolução emulada, proporção ou preferências de moldura.
- `GameRenderingPolicy` mantém Equilibrado nativo/sharp, filtros explícitos nos perfis rápidos e níveis HD nas qualidades; não foi proposta troca global de núcleo, perfil, variável manual ou regra de seleção automática.
- `GameViewModelTilt` desautoriza sensores em ON_PAUSE; coleta de rumble usa RESUMED e erros da view usam STARTED. A integração de lifecycle da GLRetroView continua sendo adicionada em `createRetroView`.
- O caminho de captura de saída faz lote SRAM/disco/estado no evento GL e preserva SRAM capturada quando a serialização de autosave falha. Não remover esse tratamento ao corrigir R1.

## Limites e hipóteses que não justificam alterações automáticas

- A inicialização excepcional de 99,5 segundos permanece sem diagnóstico em execução. Nada nesta leitura comprova uma causa ou correção.
- Não há medição de underrun, latência ou sincronização áudio/vídeo. Não alterar buffers, taxa de áudio ou baixa latência com promessa de ganho baseada apenas nas especificações da TCL.
- Não foi identificado nesta revisão um defeito audível específico. Uma auditoria de áudio completa exige ouvir teste conhecido, verificar pausa/retomada, troca de saída, mute, chamadas/foco de áudio no celular e sessões prolongadas por núcleo.
- As chamadas de slot/reset usadas pelo menu em `GlobalScope` não pertencem ao lifecycle da Activity. Existe risco de operação atrasada após sair; a dimensão real depende da serialização nativa e do fluxo do menu. Não declarar crash comprovado nem substituir o escopo sem rever o comportamento necessário quando o menu está aberto.
- `StateSyncCoordinator` usa timeout de Future, mas uma função nativa que aguarda de forma não interrompível pode continuar após o timeout. O timeout do chamador não comprova cancelamento do trabalho nativo. Exige cenário controlado de pausa/fechamento antes de alterar sincronização de multiplayer.
- As chaves legadas de SRAM e states usam nomes de arquivo. Colisões entre duas ROMs distintas com o mesmo nome merecem estudo de migração, mas uma renomeação direta quebraria compatibilidade/saves existentes e não é proposta nesta revisão.

## Encaminhamento

R1, R2 e R3 foram comunicados ao agente principal durante a leitura. As evidências acima descrevem a versão anterior às correções abaixo.

## Implementação posterior autorizada — aguardando validação central

- R1: `GameTaskQueue` fornece uma confirmação por tarefa. `requestFinish` aguarda a escrita confirmada, suspendendo a coroutine da Main; erro de gravação volta ao tratamento que mantém a sessão e restaura áudio. A admissão da escrita final espera capacidade sem executar em paralelo com escritas mais antigas. Compressão e persistência continuam em IO, e a captura continua em lote no GL.
- R2: um `GameCoreTaskGate` por sessão admite captura e destruição na mesma fila GL. `requestBackgroundSave` enfileira a captura imediatamente no chamador de ON_STOP; o trabalhador de serviço aguarda apenas seu resultado e grava os bytes, sem acessar JNI. Não existe mais caminho público `captureSaveSnapshot(false)` que autorize execução IO direta. A destruição nativa é encaminhada ao final dessa mesma fila e novas capturas são recusadas depois de fechar o gate.
- O adaptador de lifecycle preserva `GLRetroView.onCreate(owner)` e encaminha a destruição ordenada. `javap -v` confirmou que o artefato 0.14.0 tem apenas as duas anotações ON_CREATE/ON_DESTROY; não há callbacks ON_START/ON_STOP/ON_PAUSE/ON_RESUME omitidos. O renderer conserva o mesmo LifecycleOwner utilizado para observar se pode emular. Os clocks da interface 3D não foram alterados.
- A captura background usa o valor de autosave já lido no lançamento da sessão, sem consultar preferências de forma suspensiva antes de admitir o evento GL. A captura explícita de saída ainda lê a preferência atual. Como não existe alteração de autosave no menu da partida, não foi introduzida uma segunda preferência ou persistência.
- R3: encerrar fecha o canal; o consumidor drena as tarefas aceitas e então termina. Não há sentinela que possa ser recusada por falta de espaço. Cancelamento real do serviço também conclui as confirmações pendentes com falha. Timeout de uma tarefa não cancela indevidamente o consumidor.

**Limite explícito:** uma superfície destacada pode não executar novos eventos GL. A fila de persistência espera no máximo 15 segundos pela captura background já admitida, registra falha e pode encerrar em vez de prender o serviço indefinidamente. Não se invoca JNI na thread IO como fallback. A limpeza nativa não é forçada concorrentemente pela Main se a GL já encerrou; o processo de jogo é então finalizado pelo fluxo existente. Esse caso de destruição exige validação Android futura; os testes JVM comprovam ordenação/recusa/propagação, não comportamento de SurfaceFlinger/EGL ou saves em aparelho.

**Regressões adicionadas:** seis testes JVM de fila (confirmação após escrita, falha observável, drenagem com fila cheia, admissão final ordenada, timeout isolado e cancelamento do consumidor) e três de gate (captura antes da destruição, rejeição pós-fechamento, falha sem impedir limpeza e recusa explícita de enfileiramento). `git diff --check` não apresentou erros nos fontes modificados. Esses nove testes ainda não foram executados por este agente, conforme divisão de trabalho.

## Validação central posterior

Os nove testes novos passaram na rodada integrada final do coordenador, junto aos demais casos: 310 JVM no total e lint sem erros. Três asserts iniciais de identidade de exceção foram ajustados para verificar classe, mensagem e presença da exceção original na cadeia de causa, respeitando a recuperação de stacktrace de corrotinas. A revisão independente conferiu o bytecode de onDestroy e não encontrou wait/self-join interno nessa função. Nada disso comprova entrega de evento GL em uma superfície Android destacada; o limite físico descrito acima permanece.
