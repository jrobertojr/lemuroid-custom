# N64 ARM32: pesquisa de motores e decisão provisória

Data: 10/12/2026. Pesquisa independente; TCL indisponível segundo o usuário. Este documento não contém benchmark nem prova de execução JIT. Foi lido o briefing completo, AGENTS.md e o relatório de hardware.

## Decisão

Adotar **provisoriamente**, para desenvolver a prova mínima, Mupen64Plus-Next com new_dynarec ARM, RSP HLE e GLideN64 GLES3. A base preserva uma interface Libretro madura e evita introduzir Vulkan no frontend GLES. Não é um novo motor escrito do zero: integração, instrumentação e eventuais correções devem ser discriminadas. A decisão de desempenho sustentado permanece pendente de comparação na TCL com os três cores existentes.

A documentação oficial distingue variantes Android GLES2/GLES3 e avisa de problemas gráficos da variante GLES2 em sistemas GLES3; também informa que GLideN64 não está presente no ParaLLEl N64. Isso apoia investigar GLES3 para esta TV, sem provar que será a alternativa mais rápida ou correta em todo jogo. [Libretro Next](https://docs.libretro.com/library/mupen64plus/)

## Revisões inspecionadas

Consulta remota e clone shallow independente, sem modificar os núcleos existentes:

| Componente | Revisão correspondente |
| --- | --- |
| Next, develop | `8623e490a8773fcb6c10f424cebbdb0ac44e88ea` |
| Next, master, apenas inventário | `6752836de8b224febfd5708444755b77712ac939` |
| Mupen core, informação `.gitrepo` embutida | `b5e1c6fc3f33efca4980d7845e93fd38cddb7849` |
| GLideN64, informação `.gitrepo` embutida | `1cb3abf82e48667306635bc8b804e6b825d16e27` |
| RSP HLE, informação `.gitrepo` embutida | `2416bd4c698953310995d8a24b8081f9cd974354` |
| gnulib do lightning/ParaLLEl RSP, gitlink | `e54b645fc6b8422562327443bda575c65d931fbd` |
| Mupen legado local | `ab8134ac90a567581df6de4fc427dd67bfad1b17` |

Os três componentes principais são **subrepos vendorizados** no commit do Next, não submodules a buscar no HEAD remoto. Os commits `.gitrepo` registram proveniência; a árvore efetivamente compilada é a árvore do commit pai do Next mais o patch local. O único gitlink encontrado foi gnulib; desabilitar ParaLLEl RSP evita precisar admiti-lo no caminho mínimo, mas o script deve registrar/verificar a árvore efetiva. Fonte primária: [árvore fixa Next](https://github.com/libretro/mupen64plus-libretro-nx/tree/8623e490a8773fcb6c10f424cebbdb0ac44e88ea).

O HEAD develop contém correção de 24/11/2026: GLideN64 prefere o EGLDisplay corrente do frontend e só abre o default quando não existe corrente. Não transplantar para o core um proprietário de display/contexto concorrente. Isso é uma correção upstream relevante; não foi comprovada como causa de qualquer falha anterior no Lemuroid. [Commit](https://github.com/libretro/mupen64plus-libretro-nx/commit/8623e490a8773fcb6c10f424cebbdb0ac44e88ea)

## Receita ARM32 e plugins reais

Em `libretro/jni/Android.mk`, ARMv7 define `WITH_DYNAREC=arm` e NEON. `Makefile.common` acrescenta `NEW_DYNAREC=3`, `new_dynarec.c`, `arm_cpu_features.c` e `arm/linkage_arm.S`. Isso comprova a receita de compilação, **não** que um jogo executou código recompilado.

A receita JNI upstream também habilita LLE, ParaLLEl RSP, ParaLLEl RDP e Angrylion multithread para ARMv7. O candidato mínimo deve desabilitar explicitamente os plugins que não integrar/testar; apenas selecionar HLE em opções não retira código dos outros backends. Verificar o ELF e os logs resultantes. `Application.mk` upstream anuncia API21 e quatro ABIs: o módulo dedicado deve usar API23 e somente ARMv7 realmente compilado, mantendo disponibilidade explícita no processo.

O ramo Android do Makefile geral ainda referencia GCC histórico; preferir receita NDK/Clang registrada. Não copiar flags hard-float de Linux. O recipe JNI inspecionado não acrescenta fast-math global; preservá-lo ausente. O comparativo de compiladores/LTO é experimento futuro, sujeito a regressões diferenciais.

## Alternativas e limites

| Caminho | Utilidade | Decisão provisória |
| --- | --- | --- |
| Next/GLideN64 GLES3 | Base inicial de compatibilidade e framebuffer | Prova mínima; sem ganho alegado |
| ParaLLEl/Rice ou outros legados | Baseline do app e contraste de custo/efeitos | Manter; nunca promover por FPS isolado |
| Mupen legado local GLES3 | Baseline com fonte e receita já rastreadas | Manter; não supor superioridade por idade/tamanho |
| ParaLLEl RSP | LLE de tarefas especiais | Backend separado; verificar ARM32 e custo antes de oferecer |
| Angrylion | Referência visual de baixo nível | Oráculo de teste; não prometer velocidade na TCL |
| ParaLLEl RDP | Compute Vulkan | Fora da prova GLES mínima; frontend/loader32/features/driver pendentes |
| Mupen64Plus AE | Referência Android | App próprio, não biblioteca Libretro intercambiável |

Fontes primárias: [ParaLLEl N64](https://docs.libretro.com/library/parallel_n64/), [ParaLLEl RSP](https://github.com/libretro/parallel-rsp), [ParaLLEl RDP](https://github.com/Themaister/parallel-rdp), [Mupen64Plus AE](https://github.com/mupen64plus-ae/mupen64plus-ae).

## Gráficos, persistência e testes obrigatórios

A árvore inspecionada contém `hack_paper_mario_subscreen` em ColorBufferToRDRAM e tratamentos específicos de subscreen; isso não demonstra que toda a correção histórica seja equivalente nem aprova Paper Mario. O caso deve permanecer regressão de menu repetido. [Issue 2760](https://github.com/gonetz/GLideN64/issues/2760), [PR 2762](https://github.com/gonetz/GLideN64/pull/2762).

Framebuffer, cópias de cor/profundidade e sincronização não podem ser desabilitados globalmente para produzir números. Timers CPU ao redor do renderer incluem espera de GPU; não chamá-los de tempo exclusivo da GPU. Primeiro contexto/frio e shaders aquecidos exigem medições separadas. Não habilitar thread de renderização sem ownership/contexto e shutdown demonstrados.

`libretro_memory.h` define um agregado EEPROM de até 0x800 bytes, quatro Controller Paks, SRAM e FlashRAM. `retro_get_memory_data(RETRO_MEMORY_SAVE_RAM)` retorna o agregado e `retro_get_memory_size` seu tamanho. Roundtrip de bytes do agregado comprova transporte de persistência; **não comprova** comandos de save reais de cada chip. Os testes devem distinguir os dois. Nunca compartilhar estados binários automaticamente com Next/legado/ParaLLEl; namespace próprio inclui SRAM e arquivos nativos, além dos estados.

Para JIT, contar execução do código ARM emitido (entrada em bloco/chamada runtime inserida no bloco), não somente chamadas do dispatcher ou compilações. Registrar invalidation/fallback e comparar fixtures originais com interpretador. Se aparelho disponível for Moto ARM32, o resultado é funcional nesse aparelho; não representa Mali-G57 nem ganho sustentado na TCL.

## Licenças

O LICENSE raiz e os arquivos `mupen64plus-core/LICENSES`, `mupen64plus-rsp-hle/LICENSES` e `GLideN64/LICENSE` na revisão inspecionada indicam GPLv2. A página Libretro consultada rotula GPLv3: não resolver a divergência copiando um rótulo da página. Conservar os textos e copyrights da **fonte correspondente compilada** e suas licenças por arquivo. Core registra ainda BSD, zlib/libpng, Bitstream e componentes opcionais; GLideN64 possui diretório `licenses` (Glow, gles2n64, FXAA, readerwriterqueue). As dependências realmente compiladas e fontes auxiliares exigem inventário próprio no manifesto e avisos distribuídos. ParaLLEl RSP/Lightning e RDP têm licenças próprias, mesmo se o plugin for desativado no binário.

A revisão independente deve conferir que o empacotador não admite só o LICENSE raiz ou um arquivo de avisos vazio; registrar hashes de patches, fontes auxiliares, recipe e ELF, mais NDK/API/flags. Um zip de fonte correspondente deve incluir modificações locais aplicadas ou patch e instrução verificável de aplicação.

## Estado da conclusão

Pesquisa e inspeção estática concluídas. Prova JIT real, funcionamento GLES/SRAM/estado e comparação entre cores dependem dos probes de implementação. Benchmark, fidelidade de jogos, áudio ouvido e 20–30 minutos na TCL estão **pendentes**. Nenhuma ROM foi baixada nesta pesquisa; nenhum save/preferência do usuário foi alterado. Não há fundamento para anunciar o candidato como otimizado para a TCL nesta etapa.
