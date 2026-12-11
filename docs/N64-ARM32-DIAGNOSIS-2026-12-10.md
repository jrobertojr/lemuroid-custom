# N64 ARM32 — candidato experimental e diagnóstico

## Escopo e checkpoint

Pedido de 10/12/2026: núcleo adicional, fonte reproduzível, saves isolados,
APK de teste e revisão independente. Nenhuma publicação autorizada.
HEAD inicial `d4aac16706c5e58264aabef8ca992adf29cc9464`, branch inicial
`codex/release-1.17.25`. A única alteração local inicial era o briefing não
rastreado, preservado. Implementação na branch `codex/n64-arm32-experimental`.
VersionCode 277, versão 1.17.25 e assinatura existentes devem ser preservados;
este candidato não é uma nova release pública.

Durante a execução surgiram alterações concorrentes na interface Multiplayer
(`BackKeyPressTracker`, `MultiplayerHubScreen` e novo `MultiplayerUiPolicy`).
Foram preservadas no workspace. Para não incluí-las neste APK, o build final
usa checkout isolado em `C:/Temp/lemuroid-n64-test-isolated`, no HEAD inicial,
com apenas os 54 arquivos/inputs N64 explicitamente copiados. O manifesto
`build/n64-arm32-20261210/isolated-inputs.json` registra os hashes. A fonte da
integração entregue é um overlay sobre esse HEAD, separado do trabalho paralelo.

A TCL não respondeu em `192.168.15.78:5555`. O usuário confirmou que não está
em casa e que a TV não está disponível. Não foram lidas nem alteradas suas
preferências/saves. Nenhuma comparação de desempenho na TCL foi realizada.

## Equipe real e responsabilidades

- Integrador: catálogo, CoreID/Gradle, perfis, seleção/ABI, persistência,
  bloqueio multiplayer, testes JVM, APK e este diagnóstico.
- Agente `research`: pesquisa primária, decisão provisória, fixture original
  e frontend EGL de teste, sem ROM comercial.
- Agente `native`: build Next ARM32, instrumentação do JIT, patches, manifesto,
  licenças e fonte correspondente.
- Agente `audit`: inventário dos núcleos existentes e revisão independente
  dos caminhos nativos e da integração.

Os três agentes foram executados de fato, com ownership separado e troca
de achados. Pesquisa: [N64-ARM32-RESEARCH.md](N64-ARM32-RESEARCH.md).
Baseline: [N64-ARM32-BASELINE.md](N64-ARM32-BASELINE.md).
Revisão: [N64-ARM32-REVIEW.md](N64-ARM32-REVIEW.md).

## Decisão de arquitetura

Base provisória: Next `8623e490a8773fcb6c10f424cebbdb0ac44e88ea`, CPU
Mupen new_dynarec ARM, GLideN64 GLES3, RSP HLE e alternativa CXD4 compilada.
ParaLLEl RDP/RSP e Angrylion não fazem parte deste candidato. O frontend do
app continua GLES, com seu clock/pacing nativo. Não há backend Vulkan novo.

Esta entrega é uma derivação de Next: integração e instrumentação, com
adaptações Android/Libretro. Não é um motor N64 escrito do zero, nem uma
otimização comprovada na TCL. A arquitetura vencedora só pode ser escolhida
após comparar os núcleos na mesma TV e em cenas equivalentes.

## Preservação e uso

N64 ARM32 — Experimental é acrescentado ao final do enum, sem deslocar IDs,
sem migrar seleções e sem mudar o padrão Next. Apenas armeabi-v7a é produzido;
ARM64/x86 recebem indisponibilidade explícita pela ABI do processo, sem
substituição silenciosa. O experimental PS1 anterior é preservado.

Estados e miniaturas usam a identidade própria; SRAM/EEPROM/FlashRAM/Paks
expostos pelo agregado Libretro e arquivos nativos ficam sob
`saves/n64_arm32_experimental`. Não há importação automática de outros cores.
O pipeline de escrita atômica/autosave/SRAM permanece o existente.

Opções manuais são próprias do core, sem herdar chaves legadas Next, e vencem
o perfil. A prioridade jogo > sistema > geral/automático permanece. Os perfis
nativo/Desempenho/Desempenho Máximo compartilham efeitos seguros até existirem
medições que justifiquem diferenças; Qualidade/Qualidade Máxima sugerem
640×480/960×720. Esses tamanhos são configurações de saída GLideN64, não
garantia de fator exato para todo modo VI. Upscale não comprova fidelidade.

Framebuffer, cópia de cor Async, profundidade Software, LOD e filtragem
3point permanecem em todos os cinco níveis. Não há clock emulado alterado,
frameskip automático, remoção de áudio ou mudança de moldura. Temas, artes,
Locadora, atualizador e biblioteca não recebem mudanças funcionais.

Multiplayer é bloqueado na resolução de salas e no lançamento, com mensagem;
o candidato não se anuncia equivalente ao Next nem aos seus estados.

## Resultados executados e limites

255 testes JVM passaram (69 no módulo compartilhado e 186 no app), incluindo
catálogo/default preservado, identidade/ABI, isolamento das opções Next,
precedência manual nos cinco perfis e recusa de multiplayer experimental.
Build ARMv7 FreeDynamicDebug gerou APK de teste; a verificação do pacote confirmou
que os núcleos anteriores distribuídos como bibliotecas pré-compiladas permanecem
byte a byte iguais às bibliotecas do checkout. Os módulos NDS compilados de
fonte continuam no código anterior; não se afirma identidade binária de seus
novos builds em outro caminho. A assinatura/pacote/código existentes foram conferidos.
Na validação final isolada, os mesmos 255 testes passaram. Lint terminou com
zero erros, 48 avisos e três informações; nenhum aponta para o novo módulo ou
`N64Arm32CoreConfig`. A leitura anterior de 45 avisos não é o resultado final.
O relatório atual foi preservado nas evidências. `git diff --check` passou.

O Moto G54 5G conectado reportou Android 15/API35. O frontend EGL do probe
reportou **PowerVR B-Series BXM-8-256**, OpenGL ES3.2; não é a Mali da TV.
Executáveis ARMv7/API23 foram usados fora do app em `/data/local/tmp`, sem
instalar ou iniciar o Lemuroid nem acessar dados/preferências/ROMs do usuário.

No candidato final, a fixture original de SHA256
`da35d1781865ac99a5c0c307d9e04cbd4edc12986b83ede1e12b5627f85aead8`
passou dez oráculos de CPU: delay slots, aritmética/shift64, COP1/add/trunc,
comparação unordered de NaN e carga LWL/LWR. JIT e interpretador produziram a
mesma assinatura esperada. Isso é uma amostra estreita; não cobre todos os
modos FPU, exceções, TLB, código automodificável ou ROMs comerciais.

JIT foi **executado**, comprovado pelo incremento inserido no ARM emitido:
6.794.829 entradas executadas, duas chamadas de compilação, oito de invalidação,
zero chamadas contabilizadas de fallback na fixture. Interpretador: zero entradas.
São entradas repetidas/alvos internos, não blocos únicos ou instruções MIPS;
o contador uint32 exige deltas modulares em sessões longas. O revisor repetiu
independentemente os dois modos e obteve os mesmos dez oráculos/contadores.

Também passaram: load/run/unload, entrega de pixels VI escritos pela CPU antes
e depois de substituir o contexto/FBO GLES, áudio não nulo, restauração do
contador RDRAM via estado e transporte em arquivo do agregado SRAM. O RSP não
foi exercitado; não houve desenho de cenas RDP, comandos de chip EEPROM/Pak,
controle físico ou áudio ouvido. A fixture não faz transação SI: callbacks de
entrada das quatro portas ficaram zero. Manter o mapa de portas não substitui
validar controles. A leitura síncrona de pixels e a instrumentação tornam os
tempos sintéticos impróprios para afirmar ganho de desempenho.

| Núcleo ARM32, probe no Moto | Dez oráculos CPU | Apresentação VI/recriação EGL | JIT realmente executado |
| --- | --- | --- | --- |
| Candidato final | Passaram nos dois modos | Passou antes/depois | Confirmado pelo contador emitido |
| Next, binário oficial1.17.0 | Passaram nos dois modos | Pixels antes; zero depois de recriar | Não comprovado, binário não instrumentado |
| Mupen legado | Cached passou; dynarec divergiu em DADDIU alto32 e condição NaN | Cached passou | Não comprovado por contador/sampling |
| ParaLLEl/Rice320×240 | Passaram nos dois modos | Zero pixels iniciais, pixels após recriar | Não comprovado por contador/sampling |

Essas falhas são resultados do frontend/fixture diagnósticos. Exigem investigar
o contrato do backend e reproduzir no app antes de afirmar um defeito geral.
As opções sintetizadas, revisões, hashes e resultados brutos foram preservados
em [evidências](evidence/n64-arm32-20261210/manifest.json). Elas não são as
preferências efetivas do usuário. Não existe comparação causal de desempenho
entre os motores/GPU nem prova de ganho sustentado na TCL.

O revisor encontrou dois problemas na primeira proposta e ambos foram
corrigidos: cache GLideN64 ainda compartilhava `Mupen64plus/`, e a opção
ThreadedRenderer dependia de extensão do frontend não garantida. O candidato
usa cache privado e oferece apenas False; True injetado externamente recusa
o carregamento e registra a razão, sem trocar silenciosamente uma preferência.

| Alvo | Situação nesta sessão |
| --- | --- |
| TCL, opções efetivas do usuário | Pendente, aparelho indisponível |
| TCL, JIT dos três núcleos atuais | Pendente de instrumentação/execução real |
| TCL, comparação sustentada 20–30 min | Pendente |
| TCL, gameplay/imagem/áudio/controle físico | Não testado |
| Mario 64/Mario Kart/Zelda/Paper Mario/carga alta/microcódigo especial | Não testado na TCL |

Não há título aprovado para desempenho/fidelidade na TV. Buffer de áudio
não nulo não equivale a áudio ouvido; captura EGL não equivale a renderização
validada no app; contador JIT não comprova cobertura completa da ISA.

## Protocolo pendente na TCL

Usar os roteiros/métricas do briefing: identificar ROM por SHA256/região,
registrar todas as opções efetivas, preparar a mesma cena separadamente em
cada core, 2 min de aquecimento, três repetições alternadas de 3–5 min e
20–30 min sustentados nos prioritários. Medir VI/s, velocidade relativa ao
relógio da região, quadros únicos/apresentados, p50/p95/p99, pausas, áudio,
PSS/RSS e sensores disponíveis sem privilégios. Separar captura pesada do
benchmark leve e executar com instrumentação desligada para medir seu custo.

Cobrir saves reais em cópias de teste, quatro portas/C/Z/L/R/Start/Paks,
pausa/retomada, perda de EGL, saída/retorno e falhas de armazenamento antes de
aprovar um título. Não compartilhar estados binários entre cores.

## Instalação e retorno

APK local: `build/n64-arm32-20261210/VideoGame-N64-ARM32-Experimental-test.apk`,
95.756.886 bytes (91,32MiB), SHA256
`a584fe9add86089de8345729a89fb641169d3e392028f294a780bb62d61f1a2a`.
Manifesto: `build/n64-arm32-20261210/apk-manifest.json`.
Núcleo: 3.322.292 bytes, SHA256
`78660112f4e690f9f78984336e70ee2dbb70ac474f12291d17bd10359cbe968e`.
Receita/pins/licenças: [módulo](../lemuroid-core-n64-arm32/README.md).

Fonte nativa correspondente: `build/n64-arm32-20261210/n64-arm32-corresponding-source.tar.gz`.
SHA256 `afa9d33662425c088bf744afba0928d6ee08a27b35864093fe44047607e59c29`,
17.907.205 bytes; 2.309 membros verificados, incluindo receitas/fixtures finais.
Integração app/receitas: `build/n64-arm32-20261210/n64-arm32-app-integration-source.zip`
(overlay sobre o HEAD inicial; a biblioteca é reconstruída pela receita nativa).
A reprodução limpa via receita pública compilou a mesma fonte/patch do zero.
Os ELFs diferem somente em 20 bytes da seção `.note.gnu.build-id`; todos os
demais bytes, incluindo código e dados, são idênticos. Portanto o arquivo
completo não é bit a bit reproduzível. Evidência:
`build/n64-arm32-20261210/native-build-reproduction.json`. Atribuir a diferença
a metadados de caminhos de build é hipótese, não causa rastreada.

O APK de teste é um artefato local assinado, não uma release publicada. Instalar por
atualização (`adb install -r`), nunca limpar dados/desinstalar como rotina.
Selecionar o candidato manualmente em Alterar Núcleos → Nintendo 64 ou nas
Opções do jogo. As opções do core ficam disponíveis no menu habitual após
carregar suas definições; Restaurar atua apenas no escopo desse core.

Para voltar, escolher o núcleo anterior no jogo/sistema e reabrir o jogo.
Os arquivos experimentais ficam isolados, e o progresso anterior continua
no namespace do core anterior. Progresso criado no candidato não é importado
automaticamente de volta. Não apagar saves para trocar de núcleo.

## Reprodução dos checks

```powershell
python lemuroid-core-n64-arm32/tools/build_core.py --build --package --verify
./gradlew.bat :retrograde-app-shared:testDebugUnitTest :lemuroid-app:testFreeDynamicDebugUnitTest -PlemuroidAbis=armeabi-v7a
./gradlew.bat :lemuroid-app:assembleFreeDynamicDebug :lemuroid-app:lintFreeDynamicDebug -PlemuroidAbis=armeabi-v7a
python tools/validation/package_n64_arm32_test.py --apk lemuroid-app/build/outputs/apk/freeDynamic/debug/lemuroid-app-free-dynamic-debug.apk
```

O runner sintético exige `--serial` explícito; instruções e limites no
[README do probe](../tools/n64-arm32-validation/README.md). Ele acessa apenas
o seu diretório temporário e não deve ser confundido com teste de partida.

Neste ambiente, Gradle inicialmente falhou no PipeImpl/UnixDomainSockets antes
de executar tarefas. Usou-se apenas no processo de build
`JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:/Temp/lemuroid-n64-gradle-unavailable-unix-socket-directory`
para fazer o Java usar sua conexão TCP local alternativa quando não consegue
criar o socket Unix. Não houve alteração de fonte do app, firewall ou política
de segurança. Logs iniciais ficam em `build/n64-arm32-jvm.log` e
`build/n64-arm32-apk-lint.log`; a validação final isolada fica em
`build/n64-arm32-isolated-validation.log`. O empacotador final também confere
os hashes dos 28 avisos/licenças dentro do APK.
