# Pesquisa de base — PS1 ARM32 experimental

Data: 10/12/2026. Escopo: seleção técnica de fonte, contratos de integração e protocolo de medição. Este relatório não contém benchmark na TCL.

## Recomendação

Derivar **SwanStation `631f0fb31b809e0f889d7c551fe695788e39c1d3`**, revisão de 24/10/2026 confirmada por `git ls-remote` e checkout raso do repositório primário. O objetivo inicial é uma integração ARM32 revisável, com correções específicas de negociação GLES, proteção de callbacks e isolamento de arquivos. A pesquisa não demonstrou que essa revisão é mais rápida que o SwanStation já empacotado ou que o DuckStation independente relatado pelo usuário.

O fonte atual DuckStation não deve ser usado como origem de código para este derivado distribuído: a [LICENSE da revisão atual consultada](https://github.com/stenzek/duckstation/blob/ada62605141b8847e8d85d90ff978ba9c5228a1d/LICENSE) é CC BY-NC-ND 4.0; ela distingue reprodução de adaptação e não autoriza compartilhar material adaptado. O [DuckStation legado `573c837`](https://github.com/stenzek/duckstation/blob/573c8370d75d38e922fa7b9f99d9c87c1f913c5d/LICENSE), já integrado, e o [SwanStation selecionado](https://github.com/libretro/swanstation/blob/631f0fb31b809e0f889d7c551fe695788e39c1d3/LICENSE) possuem GPLv3 no arquivo principal. A distribuição precisa preservar os avisos e fornecer o fonte correspondente, patches e instruções de construção, incluindo dependências com licenças próprias. Não importar correções atuais do DuckStation apenas por terem ancestral comum.

## Comparação das alternativas

| Base | ARM32/JIT | Renderização útil ao app | Integração/dados | Situação e limitação |
| --- | --- | --- | --- | --- |
| SwanStation selecionado | `src/core/CMakeLists.txt` inclui gerador AArch32 + VIXL e `WITH_RECOMPILER=1`; AArch32 não habilita `WITH_MMAP_FASTMEM` | Software e OpenGL/GLES; Vulkan existe no upstream, mas o frontend atual é GLES | Opções v2/v1/v0 com fallback já implementadas; cartão 1 Libretro 128 KiB; estado interno versão 57, mínimo 42; controle de discos | Fonte primário disponível, pin reproduzível, foco Libretro. Não confundir suporte de compilação com recompilador efetivamente ativo no gameplay |
| DuckStation legado integrado `573c837` | Recompiladores ARM32/ARM64/x64 | Software padrão; GLES manual com correções locais `lemuroid3` | API v0 convertida por patch, controle e SRAM corrigidos localmente; arquivos próprios em `saves/duckstation`; não suporta PBP nessa revisão | Alternativa de menor mudança estrutural; ressuscitar o port antigo exige manter mais adaptações locais |
| DuckStation atual consultado `ada62605141b8847e8d85d90ff978ba9c5228a1d` | README anuncia AArch32 e outras arquiteturas | Standalone possui vários backends | Sem port Libretro atual; formato/contratos não presumidos compatíveis | Serve para comparação de comportamento do APK identificado, não para importar código sob licença atual |
| PCSX ReARMed upstream consultado `017d2fef8b789db8b46e30f3bedd99495fdc37c9` | Dynarec ARM/ARM64 e otimizações assembly, GPU NEON | Caminho software NEON é referência útil na TCL | Libretro existente; manter SRAM/estados no núcleo atual | [README primário](https://github.com/notaz/pcsx_rearmed/blob/017d2fef8b789db8b46e30f3bedd99495fdc37c9/README.md), licença principal GPLv2; não pressupor que versão recente seja mais rápida |

O SwanStation existente em `lemuroid-core-alternatives/manifest.json` registra URLs Buildbot e hashes exatos dos quatro ELF. No ARMv7, SHA256 `8324ac748ac8d68303ccd6d2735ba39ab8255207869f3a0035da3fa71479058e`. O manifesto não registra seu commit fonte. Portanto não é correto afirmar que a nova fonte avança de um commit específico do Swan anterior; consultar a versão nativa do binário e manter a distinção entre identidade de artefato e proveniência de commit. O submódulo `lemuroid-cores` referencia `fee2e824525daa22bcf318f96127fe43fa8a15ad`, porém estava não inicializado nesta leitura; não inferir o commit fonte PCSX contido no artefato do app.

## Contratos e intervenções concretas encontrados no fonte

A [interface Libretro selecionada](https://github.com/libretro/swanstation/blob/631f0fb31b809e0f889d7c551fe695788e39c1d3/src/libretro/libretro_host_interface.cpp) reconhece `OPENGLES3` na conversão de renderer, mas o cálculo `prefer_gles` em `RequestHardwareRendererContext` só inclui `OPENGLES2` e `OPENGLES_VERSION`. Isso pode pedir desktop GL antes de GLES apesar da preferência explícita do frontend. Incluir `OPENGLES3` é uma correção funcional de negociação; não comprova aumento de FPS.

Em [gpu_hw_opengl.cpp](https://github.com/libretro/swanstation/blob/631f0fb31b809e0f889d7c551fe695788e39c1d3/src/core/gpu_hw_opengl.cpp), `TryESVersions` declara quatro entradas e inicializa três (3.2/3.1/3.0); `TryDesktopVersions` declara onze e inicializa quatro. As entradas restantes ficam 0.0. Corrigir tamanhos e pedir GLES 3.0 primeiro atende ao contrato já necessário ao LibretroDroid, evitando tentativas zeradas. O efeito no driver Mali depende de teste real.

`retro_get_memory_data(RETRO_MEMORY_SAVE_RAM)` exige cartão 1 `Libretro`, retorna seu buffer; `retro_get_memory_size` retorna 128*1024. O ponteiro de cartão não recebe verificação de nulidade antes da desreferência; fortalecer esse callback é defesa de lifecycle, sem alteração de emulação. Não alterar o pipeline SRAM do frontend nem copiar cartões do usuário automaticamente.

`GetSharedMemoryCardPath` e `GetGameMemoryCardPath` usam a raiz de `GET_SAVE_DIRECTORY`. O derivado precisa subdiretório próprio para cartões secundários e outros arquivos nativos. O primeiro cartão continua SRAM padrão. Estados precisam continuar isolados por CoreID; a versão do formato não torna estados de forks intercambiáveis. Não usar compatibilidade de nome/magic como prova de compatibilidade multiplayer.

A lista anunciada de formatos inclui EXE/PSEXE/CUE/BIN/IMG/ISO/CHD/PBP/ECM/MDS/PSF/M3U. Em `src/common/cd_image.cpp`, CHD, PBP e M3U têm caminhos de abertura próprios. Lista anunciada não equivale a testar cada formato, múltiplos discos, áudio CD ou arquivos auxiliares.

## Medição quando a TCL estiver disponível

A TCL não respondeu no endereço histórico durante a coordenação desta tarefa. Medições no Moto G54 são integração em outro hardware, inclusive quando o processo usa ARM32. Elas não verificam driver Mali, aquecimento, margem de CPU da TCL ou desempenho sustentado.

1. Identificar TV/rede/ABI e o APK DuckStation independente sem reinstalá-lo nem alterar seus dados; registrar pacote, versionName/code e configurações efetivas. Revalidar caminho aberto da mídia, superfície Android e espaço livre.
2. Começar com um jogo autorizado e trecho repetível. Registrar região, hash da mídia, BIOS autorizada/hash, core/commit/hash, perfil e overrides, renderer efetivo, resolução interna/final, JIT, PGXP, aspect ratio e áudio. Usar 1x nativa, velocidade original e configurações comparáveis; widescreen do Duck legado preservado na preferência do usuário, mas registrar qualquer diferença na comparação.
3. Triagem curta: PCSX existente, Swan existente, Duck legado Software/OpenGL e candidato. Escolher apenas os relevantes para sustentação. Comparar o APK independente se identificado. Não aplicar estados de outro core para igualar o trecho; usar sequência de entrada e save de ensaio copiado quando compatível.
4. Separar inicialização, shaders frios, cache quente e sustentação. Proposta de protocolo: 30 s de aquecimento + três repetições de 120 s do trecho; depois 10 min nos dois candidatos relevantes. Alternar ordem e registrar temperatura/frequência acessíveis. Esses números são protocolo proposto, não dados já coletados.
5. Medir velocidade emulada por contador VBlank/tempo emulado e tempo monotônico, frames apresentados e duplicados separadamente, p50/p95/p99 dos intervalos, áudio produzido/consumido e underruns disponíveis, PSS/RSS e CPU. Amostra de áudio não nula prova emissão, não ausência de estalos audíveis. Gfxinfo do menu não mede emulação.
6. Acrescentar um 2D e um jogo com framebuffer/efeitos usando conteúdo autorizado e dados de ensaio. Conferir digital/analógico, reinício, abertura/saída, SRAM após relançar e roundtrip de estado. Capturar imagens comparáveis e anotar diferenças, sem considerar toda mudança visual uma regressão se for aprimoramento opt-in.

Metas de desempenho serão fixadas **após a triagem baseline e antes de avaliar mudanças de desempenho**. Se baseline estiver abaixo de velocidade integral, a meta inicial será reduzir o déficit de velocidade com ganho maior que a variação entre repetições, sem alterar o clock emulado, descartar áudio/quadros ou quebrar efeitos. Se já estiver em velocidade integral, avaliar regularidade/p95 e margem térmica em vez de FPS adicional. Exigir zero corrupção de SRAM/estado e nenhuma nova falha visual/áudio nos cenários cobertos. A precisão numérica do ganho depende da repetibilidade observada; não definir percentual arbitrário como sucesso antes da coleta.

Sem essa coleta, o resultado permanece **candidato experimental integrado**, com correções funcionais e reprodução de build. Qualquer declaração de ganho sustentado, superioridade ao APK independente ou 60 FPS universais continua sem evidência.
