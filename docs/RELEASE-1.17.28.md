# VideoGame 1.17.28 — auditoria geral

Código 280. Atualização posterior ao checkpoint público 1.17.27/279, criado antes da auditoria por solicitação do usuário. Pacote `com.swordfish.lemuroid.debug` e assinatura anteriores preservados para atualização sobre as versões existentes.

## Resultado

Corrige falhas de saves e encerramento, scanner SAF, caches/descritores, downloads, atualização, identidade de capas/biblioteca, navegação por controle e sockets/parser multiplayer. Seis especialistas e o coordenador trabalharam com revisão independente. O diagnóstico completo e os limites estão em [AUDIT-SYSTEM-2026-12-11.md](AUDIT-SYSTEM-2026-12-11.md).

Sair da partida passa a aguardar a confirmação da gravação em IO; falha mantém a sessão para tentar novamente. A captura de background é admitida na fila GL, e o serviço recebe somente os bytes para persistir. Encerramento drena tarefas aceitas sem depender de espaço para uma sentinela. Erro ao ler save não é confundido com ausência, e o backup AtomicFile participa da recuperação.

Não muda defaults de núcleos, cinco perfis, heurísticas automáticas, molduras, saves existentes ou artes aprovadas. N64 e PS1 ARM32 experimentais continuam opcionais/manuais, sem multiplayer nem promessa de desempenho TCL; fontes correspondentes acompanham os APKs.

## Validação e publicação

**310 testes JVM aprovados** (223 app, 86 shared, 1 metadata), sem falhas/erros/skips. **15 scripts JavaScript aprovados: 102 subtestes, 13 checagens customizadas e dois cenários completos de paginação. Lint: zero erros, 50 avisos e três informações**, sem supressões para mascarar os avisos. Os dois avisos adicionais em relação ao checkpoint são recomendações `UsableSpace` nas novas verificações conservadoras do atualizador, compatíveis com API23. O `validation-summary.json` anexado registra os resultados e hashes. O empacotador verifica pacote, código, assinatura, ABI única, manifestos SHA256 de núcleos/licenças, os 11 índices e todos os 51 arquivos da Locadora byte a byte. O resumo JS inclui hashes dos assets testados.

Anexos: APK ARMv7, APK ARM64, três pacotes de fontes correspondentes, `validation-summary.json` e `SHA256SUMS.txt`. O código 280 supera os builds anteriores e a release pública mantém nomes explícitos de ABI para o atualizador existente; cache de consulta de 15 minutos preservado.

Não houve instalação ou teste físico nesta rodada. A TCL não respondeu ao endereço histórico; o celular estava ausente do ADB e somente o Quest 2 foi encontrado e preservado. Não se afirma gameplay, áudio audível, fluidez sustentada ou multiplayer entre equipamentos. Downloads continuam ligados à Activity e a inicialização excepcional de 99,5 s permanece sem reprodução.

[Release pública](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.28).

Comandos de validação no checkout isolado: `:lemuroid-app:testFreeDynamicDebugUnitTest :retrograde-app-shared:testDebugUnitTest :lemuroid-metadata-libretro-db:testDebugUnitTest :lemuroid-app:assembleFreeDynamicDebug :lemuroid-app:lintFreeDynamicDebug`, com as propriedades de ABI ARM64; build ARMv7 separado com `-PlemuroidAbis=armeabi-v7a` e propriedades equivalentes dos três módulos NDS. Os 15 `tools/validation/locadora-*/test*.mjs` foram executados individualmente com Node24.15.0. Na primeira execução dos nove testes novos runtime, três comparações de identidade de exceção falharam por recuperação de stacktrace de corrotinas; os asserts passaram a exigir tipo, mensagem e causa original. A rodada integrada posterior aprovou todos os 310 testes.

| APK | Bytes | SHA256 |
| --- | ---: | --- |
| ARMv7 | 96.018.598 | b2607102f08e1d505c014abd6396020060751e1c01913af7bf841339a346151a |
| ARM64 | 99.350.003 | 8f5b3e7082d02d7139f5769ecb552b3c3e88cf1b815e988fd10ce2780f6ca64b |
