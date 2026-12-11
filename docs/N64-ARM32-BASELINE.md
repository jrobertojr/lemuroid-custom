# Auditoria N64 ARM32 — baseline de 10/12/2026

Inspeção estática inicial em `d4aac16706c5e58264aabef8ca992adf29cc9464`.
O único arquivo local não versionado no início desta auditoria era o briefing.
Não foram alterados arquivos de emulação, preferências, saves ou a TV por este
agente. A indisponibilidade atual da TCL foi confirmada pelo integrador/usuário;
baseline de execução, áudio, JIT executado e desempenho sustentado nela estão
**pendentes**. Os dados históricos de `TV-HARDWARE.md` não são novas medições.

## Cadeia efetiva de configuração

`GameLauncher` resolve núcleo por jogo > sistema > padrão e perfil por jogo >
sistema > geral/automático. `GameLoader` fornece esse perfil congelado ao
`CoreVariablesManager.getOptionsForCore`. A junção é defaults, perfil, manual;
a última ocorrência da chave vence. `GameViewModelRetroGameView` aplica ainda
as variáveis transitórias de sessão (por exemplo, multiplayer) antes de montar
`GLRetroViewData.variables`. Isso é a lista solicitada ao core, não confirmação
de que cada valor foi aceito ou executado. O catálogo nativo e os retornos de
GET_VARIABLE ainda precisam ser capturados durante um carregamento real.

`readManualOptions` lê opções legadas `cv_n64_<chave>` apenas nas chaves expostas
e lê todas as novas `cv_n64_extra_<CoreID>__<chave>`. As novas vencem as antigas.
Restaurar grava o marcador de supressão do legado por sistema/core. Visitar o
menu não grava opções. O experimental PS1 já exclui legado compartilhado;
o N64 adicional precisa da mesma exclusão para não herdar escolhas Next.

### Valores solicitados sem opções manuais

| Caminho | Todos os perfis | Nativo/intermediários | Qualidade / Máxima |
| --- | --- | --- | --- |
| Next | `cpucore=dynamic_recompiler`, `EnableShadersStorage=True`, MSAA 0, filtros/enhancement None | 320×240 | 640×480 / 960×720 |
| ParaLLEl | `gfxplugin=rice`, `cpucore=dynamic_recompiler` | 320×240 | 640×480 / 960×720 |
| Mupen legado | aspecto 4:3, RSP HLE, MSAA 0, FB True, cor Async, profundidade Software | 320×240 | 640×480 / 960×720 |

No Next, ambos os rápidos pedem bilinear standard, HybridFilter False e LOD
False; Equilibrado pede 3point, HybridFilter False e LOD True; qualidades pedem
3point, HybridFilter True e LOD True. Os defaults em aparelhos sem ABI 64 bits
anunciada são FB False, cor Off, profundidade Off e ThreadedRenderer False.
Equilibrado e qualidades sobrescrevem os três primeiros para True/Async/Software;
os rápidos conservam a política antiga. `FrameDuping=True` vem do default.
O default ARM32 `cached_interpreter` **é sobrescrito** pelo perfil em todos os
cinco níveis. Nenhum desses fatos prova JIT em execução.

Ressalva: a condição antiga usa `Build.SUPPORTED_64_BIT_ABIS`, que descreve o
aparelho, não o processo. Num celular com processo ARM32 e suporte ARM64 ela
não ativa os defaults antigos. Na TCL histórica a lista 64 bits é vazia.
O candidato deve usar `CoreCompatibility.processAbis`, que considera Process.is64Bit.

ParaLLEl recebe suas sugestões de perfil em `PerformanceProfile.kt`, não em
`CorePerformancePolicies.kt`. O legado recebe em `PsxN64CoreConfigs.kt` e não
herda as opções do Next. Valores omitidos continuam sujeitos ao default nativo.
Não chamar a tabela de lista completa das opções efetivas durante gameplay.

## Binários, fontes e plugins

`python tools/n64_baseline_inventory.py --output build/n64-arm32-baseline/elf-inventory.json`
foi executado: oito ELF reais das quatro ABIs foram lidos e identificados pelo
cabeçalho, tamanho e SHA256. O script não acessa rede/dispositivos. Pode receber
`--next-elf CAMINHO` repetido para inventariar a biblioteca real do Next.

| ARMv7 | Bytes | SHA256 |
| --- | ---: | --- |
| ParaLLEl | 6291272 | `01322b5c99e3c8e6b7f1b8ffab020c5b562a1b7fc0984ec0e1924028b1ff4890` |
| Legado | 2283368 | `21868004a111c8e3b4f7dbaa0331a15365fafb63e4bfb14384bac538bb3c0362` |

Hashes coincidem com os manifestos dos módulos. ParaLLEl é snapshot Buildbot
recuperado em 19/11; manifesto fixa o artefato, não assinatura do publicador ou
fonte reproduzível. `source-versions.json` reporta `ab48ad5` curto e o .info diz
2.0-rc2; são informações de proveniência/metadata, não revisão completa
independentemente comprovada. Strings do ARMv7 contêm opções Rice, GLideN64,
RSP, ParaLLEl-RDP e diferentes recompiladores. Isso não comprova que todos os
plugins/caminhos estão habilitados ou executáveis nesse ELF. Não extrapolar
Vulkan do .info para o frontend GLES.

Legado tem fonte `ab8134ac90a567581df6de4fc427dd67bfad1b17`, NDK27.2.12479018,
API23 e patches em `lemuroid-core-psx-n64`. Receita GLES3/LLE, dynarec ARM em
armeabi-v7a, AArch64/x64 nas respectivas ABIs e nenhum no x86. Usa `-O2`,
`-fno-strict-aliasing`, ARM mode; não há hard-float Linux na receita local.
RSP HLE é solicitado pelo perfil. Compile-time dynarec não prova execução.

Next não está no módulo adicional nem nos merged_native_libs FreeDynamic
inspecionados; `lemuroid-cores` está vazio neste checkout. A variante free
obtém o core do tag `1.17.0` de Swordfish90/LemuroidCores, armazenado em
`cores/1.17.0`. O ELF realmente usado na TV precisa ser capturado/hashado;
não presumir revisão do motor pela versão do aplicativo. A auditoria não
substitui o core baixado nem altera a pasta global.

Posteriormente foi baixado, somente para `build/n64-arm32-baseline`, o ARMv7 do
URL exato usado por CoreUpdater:
`https://github.com/Swordfish90/LemuroidCores/raw/1.17.0/lemuroid_core_mupen64plus_next_gles3/src/main/jniLibs/armeabi-v7a/libmupen64plus_next_gles3_libretro_android.so`.
São 6039728 bytes, SHA256
`34e1966167fb367ee57fd5156557772b406f712b3d72f2248e5e082e994f9ece`, ELF ARM32.
O inventário foi repetido com esse ELF (nove bibliotecas). Strings indicam
GLideN64 rev.NX e opções HLE/CXD4/ParaLLEl, não execução de cada plugin.
O hash do download ainda precisa ser comparado à cópia instalada na TCL.

## Persistência e controles

`StatesManager` já usa coreName no namespace de estados e metadados;
`statesVersion` permite recusar formatos incompatíveis. SRAM é compartilhada
por nome de ROM nos núcleos antigos; somente `CoreID.saveNamespace` opta pelo
isolamento experimental. O N64 deve entrar nessa função e também receber
`saves/n64_arm32_experimental` no GLRetroViewData. Apenas mudar CoreID não
isola SRAM ou arquivos nativos. `GameViewModelSaves` captura SRAM antes do
estado e preserva SRAM quando o autosave de estado falha; manter esse contrato
e AtomicFile. Sem importação implícita de estado/SRAM antigo.

Os três N64 usam o ControllerConfigs.N64 em portas 0–3; ParaLLEl/legado copiam
o mapa base, sem remapeamento global. Isso preserva a UI, mas não comprova
correção de C-buttons/analógico/Pak/rumble ou quatro portas. O candidato deve
verificar seu contrato nativo e roundtrip EEPROM/SRAM/FlashRAM/Controller Pak,
sem tratar o tamanho único do buffer Libretro como prova de todos os tipos.

## Mapa mínimo de integração (ownership do integrador)

- CoreID: acrescentar ao fim; GameSystem: adicionar configuração independente;
  CoreSelectionDefaults e seleção atual permanecem.
- N64Arm32CoreConfig + PerformanceProfile: cinco perfis; manual vence; não
  alterar políticas dos três N64 anteriores nem a heurística Automático.
- CoreCompatibility: ABI do processo e saveNamespace; CoreVariablesManager:
  exclusão de legado compartilhado; GLRetroViewData: diretório nativo privado.
- GameLauncher + GamePreferencesActivity: indisponibilidade clara e preservação
  da escolha, sem fallback; mensagem experimental própria, sem reutilizar PS1.
- MultiplayerContracts: excluir matching genérico e savestate sync;
  GameLauncher: bloquear sessão até validação própria.
- settings.gradle.kts + dependência app: módulo; CoreUpdaterImpl free/play:
  nunca tentar baixar do catálogo oficial um nome experimental ausente.
- Testes: catálogo/defaults, perfil/manual/reset/legado, namespace, processo ABI,
  seleção incompatível preservada, multiplayer bloqueado; sem alterar PS1.

O PS1 paralelo já inclui módulo fonte/pins/licenças, ABI ARM32, diretório privado,
isolamento SRAM/estado, exclusão multiplayer e updater. É referência, não arquivo
a substituir. Seu JIT também é apenas solicitado no relatório anterior; isso não
serve como prova da execução do JIT N64.

## Baseline de execução pendente

Nenhuma ROM do usuário foi baixada/alterada. Não houve execução dos três cores
na TCL nesta auditoria. Precisam ser preenchidos: ELF da TV, opções efetivas,
blocos recompilados executados (não só compilados), resolução real, hash/região
da ROM, cena reproduzível por core, VI/s/relógio emulado, apresentações/imagens
únicas, áudio/underruns, percentis, memória, temperatura/frequência e 20–30 min
sustentados. Sem esses dados, a escolha da base é provisória e não existe ganho
comprovado para a TCL. Testes sintéticos/offline são cobertura de correção,
não fidelidade universal ou desempenho de jogo.

## Complemento: execução sintética no Moto G54 (não TCL)

Posterior à auditoria estática, o agente de validação executou a fixture original
ampliada (SHA256 `da35d1781865ac99a5c0c307d9e04cbd4edc12986b83ede1e12b5627f85aead8`)
nos ARMv7 atuais, em frontend EGL isolado. O revisor leu os logs nas pastas
`build/n64-arm32-validation/baseline-next-expanded`, `baseline-legacy-expanded`
e `baseline-parallel-expanded320`; não repetiu essas três rodadas. Não houve
alteração desses núcleos para fazê-los passar.

| Core/modo solicitado | Oráculos CPU (10 palavras) | Amostra VI colorida antes/depois de recriar EGL | Resultado delimitado |
| --- | --- | --- | --- |
| Next cached/dynamic | Corretos | 121/0 | Falha na retomada de imagem do probe |
| Legado cached | Corretos | Presente nos dois períodos | Passa probe completo |
| Legado dynamic | Divergem alto32 de DADDIU e c.un.s NaN | Presente nos dois períodos | Falha do oracle CPU sintético |
| ParaLLEl Rice, 320×240, cached/dynamic | Corretos | 0/10 | Falha na imagem inicial do probe |

Os arquivos brutos conservam opções solicitadas, entrega de áudio, estado,
agregado de SRAM e tempos inclusivos. Não atribuir falhas de pbuffer/backend ao
app ou à TCL sem reprodução apropriada; ParaLLEl/Rice tem contrato diferente
que exige investigação. Os três atuais não expõem instrumentação de entrada ARM
emitida: JIT efetivamente executado continua não comprovado. Diferença de tempo
ou de assinatura por opção não substitui esse contador.

O revisor repetiu separadamente o candidato final, com dez oráculos corretos,
JIT emitido efetivamente executado e ciclo EGL aprovado no cenário estreito;
ver `N64-ARM32-REVIEW.md`. Isso não é baseline de gameplay nem benchmark de
desempenho da TCL. O probe faz readback síncrono de pixel e usa diagnósticos no
candidato; seus tempos não permitem anunciar ganho sustentado contra os atuais.
