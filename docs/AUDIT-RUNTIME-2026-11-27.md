# Auditoria de runtime e áudio — 27/11/2026

## Escopo e evidência

Revisão de código dos fluxos compartilhados de jogo, salvamento, áudio de interface e partes de sincronização netplay. Os achados abaixo são demonstráveis pelo fluxo do código; não representam reprodução física de todos os sintomas. Esta etapa não executou Gradle, não instalou APK e não abriu partidas na TV. A compilação e execução dos testes foram centralizadas pelo coordenador da auditoria.

## Correções

1. **Carregamento preso após falha ou retorno antecipado:** `BaseGameScreenViewModel.withLoading` liberava o estado somente no caminho normal. Agora usa `finally`.
2. **Erro de gravação tratado como sucesso:** `SavesManager` e `StatesManager` descartavam o resultado das tentativas de escrita. As falhas agora chegam ao chamador. Salvamento de slot informa erro; saída com falha de salvamento mantém a sessão aberta para nova tentativa. A gravação em segundo plano continua supervisionada pelo `GameService`, que registra falhas.
3. **Descriptor fechado antes da sincronização:** os três helpers `AtomicFile` de bytes, texto e gzip fechavam o stream antes de `finishWrite`. Agora o `AtomicFile` conserva a posse do descriptor até o commit. O gzip termina e libera o compressor usando um wrapper que não fecha o descriptor subjacente.
4. **Retentativas após cancelamento:** `runCatchingWithRetry` agora propaga `CancellationException`. Carregamento/restauração de estado e captura de preview também preservam cancelamento.
5. **Mensagens incorretas de estado:** quick load só anuncia sucesso quando `unserializeState` retorna verdadeiro. Quick save não anuncia sucesso sem estado. Restauração automática recusada em todas as dez tentativas informa falha. A captura não grava estado vazio e respeita `statesSupported`.
6. **Áudio de interface sem recuperação:** `FrontendSoundEngine` ignorava erros e escritas parciais de `AudioTrack.write`. Agora completa escritas parciais, libera o track em erro e registra diagnóstico. Um próximo evento pode criar um novo track. Isso corrige o mecanismo de recuperação; não comprova som audível em uma saída específica.
7. **Estado netplay incompleto enviado ao core:** o descompressor aceitava saída parcial quando o inflater não terminava, inclusive trailer zlib ausente, e não exigia o tamanho declarado. `inflateNetplayState` agora exige término e tamanho exato, respeita o limite antes de aceitar saída e sempre libera o inflater.
8. **Fechamento de sockets dependente de escrita bloqueada:** `MultiplayerNetplaySession.close()` enviava disconnect sob locks antes de fechar conexões; `soTimeout` limita somente leitura. Agora `closeConnectionsWithDeadline` preserva o envio no caminho normal e usa watchdog daemon independente para fechar todos os sockets após o prazo de 300 ms, mesmo se o sender estiver bloqueado. O sender fecha as conexões em `finally` e acorda imediatamente o watchdog ao terminar; o watchdog não permanece esperando o prazo no caminho normal.
9. **Compatibilidade Android 23:** o lint identificou oito usos de `AtomicInteger.updateAndGet` (API 24) e fallback `java.util.Base64` (API 26) na sessão netplay. As atualizações agora usam laço CAS com `get/compareAndSet`, preservando as mesmas transformações. Base64 usa `ByteString` do Okio já fornecido pelo OkHttp existente; funciona também nos testes JVM, sem depender dos stubs Android. Não houve nova dependência, desugaring global ou supressão de `NewApi`. O formato Base64 do protocolo permanece igual.

## Verificações preparadas

`NetplayCompressionTest` contém quatro testes JVM: roundtrip completo; rejeição de trailer truncado mesmo quando os bytes úteis já foram produzidos; rejeição de tamanho declarado menor/maior; rejeição de limite excedido, entrada corrompida e entrada vazia.

`BoundedConnectionShutdownTest` contém três testes JVM: sender bloqueado por latch não impede fechar dois sockets reais, mesmo quando um terceiro recurso lança ao fechar; encerramento normal libera imediatamente o watchdog configurado com prazo de 60 segundos; falha ao enviar disconnect ainda fecha o socket e libera ambas as threads. Os latches tornam o bloqueio determinístico, sem presumir que um buffer TCP encheu. Não são testes com peers físicos ou de tráfego em partida.

`NetplayCompatibilityTest` acrescenta três testes: vetores Base64 do RFC 4648; variantes usadas por relay (URL-safe, sem padding, whitespace e entradas inválidas); atomicidade CAS sob contenção de quatro threads, com retorno do valor atualizado. Preparados após a rodada centralizada de 74 testes aprovada; requerem novo run centralizado junto ao lint.

`git diff --check` passou para os arquivos desta frente. Os testes foram preparados para o run centralizado; este relatório não atribui aprovação a uma execução não realizada por esta frente.

O coordenador informou execução aprovada dos três testes de encerramento e quatro de compressão. No mesmo run, `RetroArchNetplayLoopbackTest.pingRttPopulatesHudStateAndHostSendResetTriggersOnRemoteReset` revelou uma expectativa antiga: o ingresso de um peer VideoGame sem estado transferível já aciona reset para iniciar a época lockstep, antes do pedido de reset explícito. O teste esperava contagem absoluta igual a um e podia observar dois callbacks. Foi ajustado para aguardar `handlesLocalInputInjection`, publicado após o callback de reset inicial, capturar a contagem de base e exigir exatamente mais um callback para o pedido explícito. Não houve ampliação de timeout, relaxamento do incremento esperado ou alteração do runtime de reset. Esse ajuste requer o rerun centralizado.

## Revisão independente da frente de downloads

Foram revisados `BoundedInput`, `LocadoraHttpBridge`, `LocadoraWebActivity`, `GitHubReleaseUpdater` e `BoundedInputTest`. Os limites durante leitura e a propagação de cancelamento do atualizador estão coerentes no código revisado. Foram comunicados dois pontos no commit de download SAF: limpeza que podia apagar uma ROM já publicada se uma operação posterior lançasse erro, e cancelamento não rechecado dentro do lock antes do rename. O coordenador informou correção com flag `committed` e nova checagem dentro do lock. Essa informação não equivale a teste físico do provider SAF.

## Invariantes preservados

- Nenhuma troca de core, versão, padrão, regra de seleção, perfil ou preferência do usuário.
- Nenhuma alteração de ROMs, saves existentes, formato/caminho de saves ou isolamento de estados por core.
- Nenhuma alteração de molduras, shaders, artes, geometria, relógio gráfico ou comportamento decorativo por perfil.
- Nenhuma alteração do protocolo de rede ou promessa de compatibilidade nova entre peers/ABIs.
- Mensagem nova de falha de salvamento em recursos padrão e pt-BR.

## Limites e pendências de validação

Não foram medidos FPS, velocidade emulada, latência de áudio, volume, rota HDMI/Bluetooth, reprodução após desconexão de saída, saves em armazenamento cheio, pausa/retorno com controle físico ou partidas multiplayer entre aparelhos. O áudio de emulação permanece fornecido pelo LibretroDroid; não houve atualização ou modificação especulativa dessa dependência.

O fechamento por prazo não depende de adquirir os locks de escrita. Se um lock externo permanecer retido indefinidamente por motivo alheio ao socket, o watchdog ainda fecha todos os sockets e termina; o sender daemon só pode concluir ao recuperar esse lock. O cenário de teste libera o latch após confirmar o fechamento independente.

## Resultado da integração centralizada

A execução final passou: build ARMv7, 80 testes JVM, 8 testes Node e lint sem erros (45 avisos triados). O resultado se refere ao conjunto integrado, incluindo esta frente; não equivale a teste visual, áudio audível ou gameplay na TV. Detalhes e evidências em [AUDIT-SYSTEM-2026-11-27.md](AUDIT-SYSTEM-2026-11-27.md).
