# Revisão independente N64 ARM32 — 10/12/2026

Revisor: agente separado do integrador e do autor do núcleo/probe. Escopo:
diff compartilhado contra `d4aac16706c5e58264aabef8ca992adf29cc9464`, configuração
N64 e patch nativo. Não é aprovação de gameplay. A reprodução independente em
dispositivo está registrada abaixo.

## Integração Android/Kotlin

Revisado: CoreID acrescentado ao fim; GameSystem conserva as três opções N64
anteriores e seus defaults; N64Arm32CoreConfig não herda defaults rápidos do
Next. Perfis nativos conservam FB/cor/profundidade/LOD, sem overclock ou
frameskip; qualidades só sugerem resolução maior. Variáveis manuais vencem e
o legado compartilhado é excluído para ambos os experimentais. Opções PS1
permanecem isoladas. Compatibilidade considera ABI do processo, sem fallback
silencioso. SavesManager recebe namespace pelo CoreID, GLRetroViewData recebe
diretório nativo privado e estados já são separados por coreName/version.

GameLauncher bloqueia multiplayer do candidato; resolver genérico e sincronização
de estado o excluem. Updaters free/play não tentam baixar nome experimental no
catálogo oficial. Mensagens preservam seleção incompatível. Não encontrei
alteração de tema/moldura/arte, pipeline de pacing, seleção automática ou opções
dos três N64 atuais no diff examinado. Isso é revisão de código, não execução da
UI ou garantia de preservação em falhas físicas de armazenamento.

## Instrumentação ARM32

O incremento do contador é emitido em `instr_addr[i]` antes das cargas de
registradores para entrada inicial/alvo de branch. Sequência: PUSH r0/r1,
materializar endereço, LDR, ADD sem S, STR, POP. `emit_movimm` usa MOV/MVN ou
MOVW/MOVT sem S no ARMv7; não chama C e não altera VFP. Preserva registradores
vivos e flags, com delta de pilha múltiplo de oito. Isso é análise estática da
sequência, não execução diferencial. Exige conferir o ELF final e executar a
fixture em recompilador e interpretador. O contador é de **entradas em código
emitido**, incluindo alvos internos e repetidos; não é número de blocos únicos,
instruções MIPS ou VI. uint32 exige deltas modulares e pode dar volta em sessões
longas. Compilações/invalidações não demonstram execução isoladamente.

Diagnósticos só devem ser lidos/resetados entre retro_run, na mesma thread de
emulação. Alterar habilitação não reescreve blocos já emitidos; habilitar antes
de load. Tempo agregado de retro_run inclui trabalho/esperas de outras etapas;
tempo de tarefa RSP também inclui o trabalho delegado, não é tempo puro da CPU
MIPS ou da GPU. Não atribuir ganho de desempenho a essa instrumentação.

## Achados enviados aos autores

1. Cache GLideN64 ainda compartilhado no primeiro patch: alterar apenas
   ConfigGetSharedDataFilepath/retro_init não muda GetUserCachePath. O caminho
   efetivo passa por `custom/GLideN64/mupenplus/CommonAPIImpl_mupenplus.cpp`,
   getRetroArchDir, que ainda concatenava `Mupen64plus/`. Corrigir para namespace
   próprio e incluir no patch/manifesto. **Corrigido e conferido no patch final.**
2. ThreadedRenderer manual True dependia de extensão RetroArch
   GET_CLEAR_ALL_THREAD_WAITS_CB, mas unload/serialize chamavam o ponteiro sem
   verificar suporte. Default False não protege escolha manual. Deve recusar
   configuração incompatível com diagnóstico explícito ou restringir a definição
   ao suporte real. Não implementar fallback silencioso nem anunciar thread
   validada sem teste de contexto/fila/encerramento. **Corrigido:** catálogo só
   anuncia False; True injetado externamente recusa load com log explícito.

## Checkpoint de fonte e ELF

Receita `--verify` executada pelo revisor: passou ELF ARM32, SHA256 do binário,
patch e avisos retidos, ABI única sem placeholders. ELF revisado de 3322292 bytes,
SHA256 `78660112f4e690f9f78984336e70ee2dbb70ac474f12291d17bd10359cbe968e`.
`llvm-readelf -d/-A` confirma SONAME próprio e NEEDED somente liblog, libEGL,
libGLESv3, libc, libm e libdl; sem runtime C++ externo. Atributos ARMv7, VFPv3,
NEON e alinhamento oito bytes; receita Android não introduz hard-float Linux.
Nenhuma garantia geral de acessos desalinhados é deduzida desses atributos.

Clone independente local em `C:/Temp/n64-arm32-review-source`, checkout do commit
completo `8623e490a8773fcb6c10f424cebbdb0ac44e88ea`: `git apply --check` do
patch final passou. Não recompilei todo o motor neste checkpoint. Fonte vendored
está fixada pelo mesmo commit; .gitrepo registra core b5e1c6fc3f33efca4980d7845e93fd38cddb7849,
GLideN64 1cb3abf82e48667306635bc8b804e6b825d16e27 e RSP HLE
2416bd4c698953310995d8a24b8081f9cd974354. A lista de avisos conserva GPL e
componentes com caminhos originais; arquivo correspondente inclui fontes e testes.

O revisor leu os resultados do autor em `build/n64-arm32-validation/candidate-final`:
o hash do core corresponde ao ELF acima, seis palavras da assinatura batem nos
dois modos, e dynarec registra 6794829 entradas/2 compilações, cached registra 0.
Amostra de pixel VI colorido antes e após recriar contexto passou. Isso cobre
renderização simples CPU→VI, sem microcódigo RSP, triângulos ou efeitos de jogo.
Tempos do probe incluem readback síncrono de pixel/diagnósticos; não sustentam
comparação de desempenho de jogo. SRAM é roundtrip do agregado via arquivo
temporário, sem simular protocolos EEPROM/Flash/Pak nem validar reinício do jogo.
Callbacks de entrada com zeros não comprovam controle funcional/rumble.

## Reprodução independente final (fixture ampliada)

Após a rodada inicial de seis palavras, o autor ampliou a fixture para dez
oráculos: round.w.s/trunc.w.s com 1.5, LWL/LWR big endian e c.un.s com NaN,
além dos casos originais. O revisor examinou os opcodes/fontes e o limite de
RDRAM do probe foi atualizado para 0x10044 (inclui o contador restaurado).
Os resultados iniciais acima permanecem como evidência da fixture anterior.

O revisor compilou de novo o frontend de teste e executou os dois modos no
Moto G54, processo ARM32, serial ZF524GDZ4K, sem abrir/instalar o app e sem
acessar dados do usuário. Comando:

```powershell
python tools/n64-arm32-validation/run_probe.py --source C:/Temp/n64a32-20261210/src --core lemuroid-core-n64-arm32/src/main/jniLibs/armeabi-v7a/libn64_arm32_experimental_libretro_android.so --output build/n64-arm32-validation/reviewer-independent --serial ZF524GDZ4K
```

Fixture ampliada de 2097152 bytes, SHA256
`da35d1781865ac99a5c0c307d9e04cbd4edc12986b83ede1e12b5627f85aead8`.
Core mantém o hash final indicado acima. Ambos retornaram exit0/PROBE PASS.
As dez palavras em ambos os modos foram
`4e363454 0000000f ffffffff 00000000 40700000 00000005 00000002 00000001 22334455 00000001`.
Cached: zero entradas emitidas; dynarec: 6794829 entradas, 2 compilações,
8 invalidações e zero chamadas de helper cached contabilizadas nessa fixture.
Isso confirma execução real de código ARM emitido **nesta execução sintética**.

Ambos entregaram 131 callbacks HW, 96268 frames de áudio/192532 amostras não
nulas, pixels VI coloridos em 121 amostras antes e 9 depois da recriação EGL;
estado de 16793412 bytes restaurou o contador e agregado persistente de 296960
bytes passou o roundtrip estreito. Consultas de input: zero nas quatro portas;
a fixture não faz SI polling e não valida mapeamento ou comandos de controle.
Os logs e results.json ficam em `build/n64-arm32-validation/reviewer-independent`.

O revisor também leu as rodadas ampliadas do autor para os três atuais; não as
reexecutou: Next passa dez oráculos mas a amostra de cor após recriação é zero;
legado cached passa e dynarec diverge na palavra alta de DADDIU e comparação NaN;
ParaLLEl com Rice 320×240 explícito passa os dez oráculos, mas tem zero amostras
coloridas antes e dez depois da recriação. São falhas delimitadas do probe,
contrato/backend/configuração a investigar, não defeitos gerais comprovados do
aplicativo ou da TCL. Os atuais não têm contador emitido e seu JIT permanece
**não confirmado por instrumentação**, mesmo quando a opção foi solicitada.

## Limites da revisão

Sem TCL disponível: nenhuma comparação de ganho, áudio audível, controle físico,
temperatura/frequência, efeitos especiais, ROM comercial ou sessão sustentada
foi validada pelo revisor. Não confundir hash correto, init ou fixture sintética
com fidelidade universal. Sem bloqueio estático restante nos caminhos examinados;
aprovação fica restrita a candidato experimental opcional, sem alegação de ganho
TCL e com pendências explícitas de validação real.

## Conferência final dos materiais acompanhantes

Na revisão dos assets, o autor identificou a omissão do arquivo
`GLideN64/licenses/GlideHQ/gpl-2.0.txt` pelo scanner inicial. O scanner foi
ampliado; o revisor pediu também preservar nomes com sufixo `license` e os
avisos existentes apenas nos headers dos auxiliares compilados. A verificação
foi repetida: manifesto final com 28 avisos e todos os hashes corretos, incluindo
GlideHQ, documentos GPL/LGPL/font, png.h, zlib.h, xxhash.h, unzip.h/zip.h/ioapi.h
e libretro.h. Não foi identificada outra omissão material dos componentes
examinados; a fonte completa preserva também os copyrights por arquivo.
Essa atualização altera assets/APK, sem mudar o hash do ELF executado.

O revisor abriu o arquivo correspondente e confirmou os headers/licenças acima
entre os 2307 membros da versão então disponível. Também conferiu os 15 hashes
dos logs/JSON em `docs/evidence/n64-arm32-20261210/manifest.json` e a igualdade da
cópia de elf-inventory.json com o inventário produzido. O diagnóstico final foi
conferido contra os resultados: distingue Moto/TCL, validações pendentes,
JIT executado versus solicitado e falhas específicas do probe/backend.

Reprodução limpa do autor foi verificada novamente pelo revisor, comparando os
dois ELF: mesmo tamanho 3322292, exatamente 20 bytes diferentes nos offsets
508–527 (.note.gnu.build-id), todos os demais bytes iguais. Hash normalizado
`c6dbd6a63e7fe54ff32bfe30861f3daf750af3675e3d19aa9267cf98f39b89a9`.
Não é um artefato byte a byte idêntico; atribuir a diferença aos caminhos de
debug anteriores ao strip continua uma inferência, como registra
`build/n64-arm32-20261210/native-build-reproduction.json`.

## Escopo isolado do APK final

Alterações concorrentes de outra tarefa apareceram posteriormente no checkout
principal em BackKeyPressTracker.kt, MultiplayerHubScreen.kt e o novo
MultiplayerUiPolicy.kt. Elas foram preservadas e ficaram fora da entrega N64.
O integrador criou `C:/Temp/lemuroid-n64-test-isolated` no HEAD inicial
`d4aac16706c5e58264aabef8ca992adf29cc9464` e copiou somente os inputs com
ownership N64, registrados em `build/n64-arm32-20261210/isolated-inputs.json`.

O revisor conferiu separadamente:

- 54 registros e 54 caminhos únicos; todos os SHA256 coincidem com os arquivos
  do checkout isolado e com os respectivos arquivos N64 do checkout principal.
- HEAD isolado coincide com a referência inicial. O diff dos arquivos rastreados
  não contém caminho fora dos 54 inputs autorizados.
- BackKeyPressTracker.kt e MultiplayerHubScreen.kt estão sem diff em relação ao
  HEAD inicial; conteúdo idêntico após normalizar apenas CRLF/LF do checkout
  Windows. Não são cópias das alterações concorrentes posteriores do root.
- MultiplayerUiPolicy.kt não é rastreado no HEAD inicial e está ausente no
  checkout isolado. Nenhum desses três arquivos consta do manifesto N64.

As alterações compartilhadas do checkout isolado são as mesmas já revisadas
neste documento (hashes confirmados). Build, JVM e lint finais devem ser
atribuídos a esse checkout isolado; execuções anteriores no root permanecem
como evidência anterior e não substituem a verificação do artefato final.
O revisor não alterou nenhum dos arquivos externos ou código de produção.
