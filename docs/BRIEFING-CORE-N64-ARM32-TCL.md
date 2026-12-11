# Briefing executável — núcleo N64 ARM32 dedicado à TCL

Data da pesquisa: 10/12/2026. Estado: projeto proposto; nenhum núcleo novo foi implementado ou medido nesta pesquisa.

## 1. Pedido para a nova sessão

Crie uma equipe de agentes para pesquisar, desenvolver e integrar ao Lemuroid um **núcleo adicional N64 ARM32**, provisoriamente chamado **N64 ARM32 — Experimental**, especializado no hardware da minha TV TCL. Leia este documento inteiro e o `AGENTS.md` antes de trabalhar.

Quero a maior fidelidade e o melhor desempenho sustentado possíveis nesse aparelho: imagem correta, velocidade original, áudio estável, controles responsivos e saves seguros. Use uma base aberta madura, preserve autoria/licenças e desenvolva melhorias demonstráveis. Não basta renomear uma biblioteca ou mudar suas opções e declarar que foi criado um emulador novo. Identifique separadamente integração, configuração, correções e otimizações de código.

“Perfeito” é a intenção do produto, não uma garantia técnica de todo o catálogo. Trabalhe para atingir critérios por jogo e documente honestamente os limites do hardware. Não confunda abrir um menu, passar um probe, apresentar 60 quadros/s ou repetir imagens com executar corretamente uma partida em velocidade integral.

Execute pesquisa, implementação, builds e testes disponíveis sem parar apenas em uma proposta. Se a TV estiver indisponível, avance com código e validação possível, mantendo benchmark e aprovação na TCL como pendentes. Não invente resultados, não substitua a Mali pelo celular como prova de desempenho e não publique release nesta tarefa sem pedido específico do usuário nessa sessão.

## 2. Hardware alvo e limites conhecidos

Fonte obrigatória: [TV-HARDWARE.md](TV-HARDWARE.md). Dados reportados pelo aparelho em 19/11/2026; revalidar ao conectar.

| Item | Referência para o projeto |
| --- | --- |
| TV | TCL, identificação Android Smart TV Pro; modelo comercial exato não confirmado |
| SoC | Amlogic AMLT963D4 reportado pelo firmware |
| CPU | Quatro CPUs; ARM implementer 0x41/part 0xd05; faixa anunciada até 1,908 GHz, sem comprovação de frequência sustentada |
| Processo Android | **Somente ARM32**: armeabi-v7a/armeabi; nenhuma ABI de aplicativo ARM64 |
| GPU | Mali-G57; OpenGL ES 3.2 reportado; driver r44p0 conforme relatório |
| Vulkan | 1.1/compute anunciado; recursos reais e estabilidade ainda não testados |
| RAM | Aproximadamente 1,87 GiB visíveis; cerca de 654 MiB disponíveis em uma coleta antiga, não orçamento garantido |
| Sistema | Android 12/API 31; preservar minSdk 23 do aplicativo |
| Tela | Painel reportado 4K; override Android 1080p; separar resolução de saída da resolução interna emulada |
| ROMs | Pendrive via árvore SAF global do aplicativo |

Não compilar apenas ARM64 porque a CPU anuncia ARMv8. Não presumir quatro vezes mais velocidade por haver quatro CPUs. Não usar root, alteração permanente de governor, overclock ou desativação de proteções térmicas como requisito.

## 3. Estado atual do aplicativo: auditar antes de modificar

Hoje o catálogo N64 contém Mupen64Plus-Next, ParaLLEl N64 e Mupen64Plus legado. Os três são referências de comparação; manter disponíveis e preservar a seleção atual do usuário.

Ler, pelo menos:

- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/CoreID.kt` e `GameSystem.kt`.
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/PsxN64CoreConfigs.kt`.
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/preferences/CorePerformancePolicies.kt` e `PerformanceProfile.kt`.
- `lemuroid-core-psx-n64/manifest.json`, patches e receitas; inventário/manifests de `lemuroid-core-alternatives` e dependências que fornecem o Next.
- [PSX-N64-CORES-2026-12-10.md](PSX-N64-CORES-2026-12-10.md), [FIVE-PERFORMANCE-PROFILES-2026-11-30.md](FIVE-PERFORMANCE-PROFILES-2026-11-30.md), [CORE-GRAPHICS-OPTIONS-2026-12-10.md](CORE-GRAPHICS-OPTIONS-2026-12-10.md), [GAME-LAUNCH-PREFERENCES.md](GAME-LAUNCH-PREFERENCES.md).
- `lemuroid-core-ps1-arm32` como referência de integração isolada, não como implementação N64.

Achado importante desta inspeção: `GameSystem.kt` contém um default ARM32 `cached_interpreter`, mas `CorePerformancePolicies` solicita `dynamic_recompiler` para o Next. Portanto, **não concluir pelo primeiro arquivo que o jogo está rodando em interpretador**. Rastrear default → perfil → preferências manuais → variáveis recebidas pelo core → implementação efetivamente executada. O mesmo vale para framebuffer e caches.

O ParaLLEl tem configuração base Rice/recompilador no aplicativo; conferir o binário, os plugins realmente compilados e as opções efetivas. Não presumir que tudo da documentação upstream está presente na revisão embarcada.

## 4. Pesquisa: acertos, falhas e implicações

Fontes primárias consultadas em 10/12/2026. Uma issue é relato em uma versão/ambiente; não comprova defeito na TCL ou em todas as versões. Revalidar estado e revisão de cada correção antes de transplantá-la.

| Família/componente | Acerto aproveitável | Limite ou risco | Decisão inicial proposta |
| --- | --- | --- | --- |
| Mupen64Plus-Next + GLideN64 | Base Libretro com recursos de compatibilidade e gráficos configuráveis | Custo de shaders, buffers e particularidades de jogos; mais recursos não significam mais velocidade | Primeiro candidato à base de fidelidade; comparar sua revisão com as alternativas [S1, S2] |
| ParaLLEl N64 + Rice/Glide64/glN64 | Renderizadores legados com requisitos menores | Recursos/efeitos e cobertura podem diferir; rapidez não prova imagem correta | Referência de desempenho e eventual caminho opcional validado por jogo [S3] |
| Mupen64Plus legado integrado | Fonte e compilação locais já rastreáveis | Código antigo pode perder correções; ser menor/antigo não prova ser mais rápido | Baseline obrigatório, não vencedor presumido [S4 e manifest local] |
| RSP HLE | Executa operações reconhecidas em nível mais alto | Microcódigos e tarefas especiais exigem cobertura correta | Candidato inicial eficiente; registrar tarefas não suportadas e testar alternativa [S5] |
| RSP LLE/CXD4/ParaLLEl-RSP | Alternativas para estudar tarefas que HLE não resolve | Custos e suporte de recompilação variam por implementação/ABI | Verificar ARM32 e medir antes de oferecer; não confundir RSP com RDP [S1, S3, S6] |
| Angrylion RDP Plus | Referência de renderização de baixo nível, com paralelismo no rasterizador | O custo no processador precisa ser medido; mais threads disputam CPU com emulação | Oráculo visual/testes offline; não presumir execução integral na TCL [S7] |
| ParaLLEl-RDP | RDP em Vulkan compute visando precisão comparável à referência | Depende de recursos/driver, integração Vulkan e custo do restante da emulação | Pesquisa secundária, condicionada a prova de capacidade; não é substituição direta no frontend GLES [S8] |
| Mupen64Plus Android Edition | Referência de integração Android e organização de emulador/plugins | Aplicativo próprio não é core Libretro intercambiável | Estudar decisões e medir diferenças, não copiar a Activity como solução [S9] |

### Falhas concretas que viram testes de regressão

- **GLideN64 #2760:** atraso ao abrir o menu de Paper Mario foi relatado em Android e corrigido pelo PR #2762, confirmado e integrado em 2023. Conferir se a revisão embarcada contém a correção e testar menu repetidamente. Não tratar o relato histórico como bug atual comprovado [S10].
- **GLideN64 #2630:** discussão de custo de shaders/cópias em dispositivos modestos inclui Mali antiga e GLES2. Usar como hipótese para profiling, sem transportar seus resultados para a Mali-G57/GLES3. Otimizações que deixaram a imagem errada não são solução fiel [S11].
- **Next #666:** relato aberto na consulta descreve pausa intermitente em Ocarina of Time com recompilador em um PC Intel. Incluir abertura/troca de equipamento nos testes; não é prova de problema ARM32 nem justificativa para desativar globalmente o JIT [S12].
- **Framebuffer e leitura de RDRAM:** cortes nessas operações podem retirar efeitos; testar cor/profundidade, transições e menus em vez de aplicar um desligamento global. Modos assíncronos também precisam de conferência visual [S1].

Conclusão de projeto, ainda **hipótese**: começar por CPU Mupen com recompilador ARM32 comprovado, RSP HLE quando compatível e GLideN64 GLES3 em resolução nativa. Comparar com o caminho ParaLLEl/legados. Escolher a base após medições; não juntar implementações divergentes às cegas. Se outra combinação for melhor e correta, registrar a decisão com evidências.

## 5. Arquitetura proposta

### 5.1 Núcleo e build isolados

- Novo módulo sugerido `lemuroid-core-n64-arm32`, biblioteca `libn64_arm32_experimental_libretro_android.so` e novo CoreID acrescentado ao fim do enum.
- ARMv7/API23 primeiro, mantendo todas as ABIs e os núcleos anteriores do aplicativo. Não adicionar binários falsos para ABIs não implementadas. A disponibilidade usa a ABI do **processo**, com mensagem clara em processos incompatíveis; nunca trocar a seleção silenciosamente.
- Base e submódulos fixados por commit completo, toolchain/flags registrados, fonte correspondente, patches revisáveis, manifesto SHA256 e avisos de licença de cada componente. Não usar apenas “latest”.
- Preservar interface Libretro, callbacks e opções compatíveis com LibretroDroid 0.14. Expor definições v0 quando necessário, strings estáveis e padrão primeiro, conforme a integração existente.
- Nome de versão nativa distinto. Se só houver configuração/empacotamento sem mudança de motor, dizer isso explicitamente.

### 5.2 CPU: fidelidade antes de atalhos inseguros

Instrumentar blocos recompilados **executados**, compilações/invalidações, retornos ao interpretador e tempo por etapa. Uma flag JIT habilitada ou símbolo no ELF não basta. Manter comparação diagnóstica com interpretador em pequenos testes sintéticos.

Investigar gargalos reais em tradução MIPS→ARM32, acessos à memória, TLB, invalidação de código automodificável e exceções. Validar delay slots, operações inteiras de 64 bits, COP1/FPU, arredondamento, NaN e acessos desalinhados. Otimizar apenas os caminhos medidos, com fixtures originais e comparação diferencial quando viável.

Respeitar ABI Android armeabi-v7a, alinhamento e coerência de cache de instruções. Não importar flags hard-float de receitas Linux diretamente para a ABI Android. Não desativar verificações de memória, proteções de execução ou SELinux. Não usar `-ffast-math` global como atalho para corrigir desempenho; comparar opções do compilador e LTO com regressões de execução/estado, não só tamanho.

Não “ganhar FPS” alterando clock emulado, contagem de ciclos ou velocidade do jogo sem tornar isso uma opção explícita, separada e validada. Preservar o timing correto no padrão.

### 5.3 RSP, gráficos e Mali

Tratar CPU, RSP, RDP e VI como etapas diferentes. Medir o custo de cada uma e as esperas entre elas. Suporte a microcódigo especial deve ser identificado; não continuar desenhando silenciosamente com um caminho incompatível.

No GLES, investigar trocas de FBO, blits, leituras GPU→CPU, sincronização, compilação de shaders e mudanças de estado redundantes. Simplificar trabalho preservando seu resultado. Usar timers GPU somente se suportados e válidos; CPU esperando GPU não é tempo de CPU do emulador.

Cache de programas/texturas deve ter limite, invalidação e identidade por versão do core, GPU/driver e opções relevantes. Cache corrompido/incompatível deve ser descartável sem apagar saves. Medir primeira execução e execução aquecida separadamente; não esconder travamentos da primeira partida no resultado.

Evitar `glFinish` e leitura síncrona desnecessários, mas não remover barreiras exigidas pela correção. Testar FBO obtido do frontend, pitch/unidades de framebuffer, perda/recriação EGL e callbacks após unload. Core não pode manter referência inválida à superfície ou usar recursos de contexto destruído.

Thread de renderização é um experimento A/B, não default obrigatório: registrar ownership do contexto, fila limitada, latência, sincronização e encerramento. Não criar quatro trabalhadores por haver quatro CPUs. Comparar um caminho simples com paralelismo pequeno.

Vulkan é uma frente separada: conferir loader de 32 bits, features/extensões exigidas pela revisão do ParaLLEl-RDP, compilação e sincronização antes de benchmark. O frontend atual negocia GLES; criar um backend Vulkan exige trabalho de integração explícito. Se inviável, registrar e continuar no GLES, sem simular suporte.

### 5.4 Áudio, tempo e memória

- Preservar taxa/tempo do jogo; medir entrega e consumo de amostras, underruns, latência e deriva. Buffer maior pode esconder cortes e piorar resposta; medir ambos.
- Distinguir VI/s emulados, imagens únicas, apresentações e velocidade do relógio emulado. Jogos de 20/30 FPS e regiões PAL não devem receber meta artificial de 60 FPS.
- Pacing usa o pipeline nativo existente, sem novo loop Compose e sem dormir arbitrariamente dentro do core. Evitar dois limitadores concorrentes.
- Separar custo de leitura SAF/descompressão/cache da emulação. Não extrair/copiar continuamente a ROM a cada frame nem mudar a pasta global.
- Orçamentos de cache devem ser definidos após medir PSS/RSS, memória nativa/gráfica e pressão real; os 654 MiB históricos não são reserva disponível.
- Coletar frequência/temperatura quando permitido, sem elevar privilégios. Ganho em aparelho frio que desaparece em 20 minutos não é ganho sustentado.

## 6. Perfis: manter os cinco e preservar a imagem correta

As linhas abaixo são propostas para **o novo núcleo**. Não reescrever a política dos três núcleos existentes nem trocar o Automático, que continua escolhendo os três níveis intermediários.

| Perfil | Direção proposta |
| --- | --- |
| Desempenho Máximo | Nativo, sem embelezamentos; caminho mais econômico comprovadamente correto para o jogo; otimizações de trabalho/caches antes de sacrificar efeitos |
| Desempenho | Nativo, menos pós-processamento, precisão funcional preservada e pacing validado |
| Equilibrado | Referência de aspecto/timing/efeitos nativos do console; sem upscale ou alteração criativa de cores |
| Qualidade | Melhorias de resolução/filtragem mensuráveis e opcionais, inicialmente estudar 2×; não chamar aumento de resolução de aumento de fidelidade |
| Qualidade Máxima | Estudar 3× ou limite adequado à TV; custo e compatibilidade explícitos, sem prometer velocidade integral |

Nem todos os jogos usam uma resolução fixa; respeitar VI/interlace e modos próprios do jogo. 320×240 é referência comum de baseline, não regra universal que pode cortar a imagem.

Não tornar Rice obrigatório nos rápidos nem remover framebuffer universalmente para criar diferença entre perfis. Caminho alternativo só com evidência por ROM/revisão e apresentação clara da escolha. Se não houver diferença segura entre dois perfis em certo jogo, informar a limitação em vez de introduzir defeitos.

Widescreen forçado, alteração de cores, iluminação adicional, texturas HD, overclock emulado e blending impreciso são modificações de apresentação/compatibilidade, não fidelidade original. Não ativar automaticamente. Preservar molduras e suas escolhas em todos os perfis.

Preferências: jogo > sistema > geral/automático; opções manuais do core prevalecem sobre sugestões de perfil, com exceção de valores tecnicamente inválidos que devem produzir aviso claro. Aplicação na próxima abertura; opção de restaurar padrão por sistema/core. Não sobrescrever escolhas apenas por visitar o menu.

## 7. Saves, seleção, controle e segurança da integração

- Namespace próprio para estados, metadados de versão e arquivos nativos em `saves/n64_arm32_experimental`. Não importar automaticamente estados binários de Next/ParaLLEl/legado.
- Inspecionar como o upstream expõe EEPROM/SRAM/FlashRAM e Controller Pak em Libretro; fazer roundtrip de cada tipo realmente suportado. Não presumir que toda memória persistente é um bloco com tamanho único.
- Manter SRAM capturada se o autosave de estado falhar. Gravação atômica e cópia de segurança antes de testar qualquer importação futura; não usar o save do usuário como fixture destrutiva.
- Validar quatro portas, eixo analógico, zona morta, C-buttons, Z/L/R/Start e Pak/rumble, evitando remapeamento global dos outros sistemas.
- Novo núcleo fica opcional e não padrão; não migrar escolhas por jogo/sistema. Preservar o experimental PS1 paralelo e alterações locais de outras sessões.
- Multiplayer não deve anunciar equivalência com outros cores ou estados. Bloquear o candidato até existirem identidade própria, compatibilidade e sincronização comprovadas.
- Não alterar artes, temas, navegação, Locadora, biblioteca, atualizador ou pasta global para admitir esse núcleo, salvo ajuste mínimo demonstravelmente necessário e revisado.

## 8. Equipe solicitada para a outra sessão

Use agentes reais, respeitando o limite de concorrência disponível. Os papéis podem rodar em ondas. Não invente uma equipe numerosa sem agentes executando trabalho.

| Papel | Responsabilidade e entrega |
| --- | --- |
| Coordenador/integrador | Mapa de arquivos, baseline, plano de etapas, integração única e registro de decisões |
| Pesquisa de motores | Upstreams/pins/licenças, correções relevantes e matriz de candidatos com fontes |
| CPU/JIT ARM32 | Instrumentação, testes diferenciais e otimizações do caminho realmente executado |
| GPU/RSP | Profiling GLES/Mali, fidelidade de efeitos, caches e testes de microcódigo |
| Android/Libretro | Build, ABI, lifecycle, opções, perfis, saves e controles |
| Validação independente | Revisão do diff, reprodução de medições e contestação de ganhos sem evidência |

Dar ownership de arquivos/módulos a cada agente. Um integrador cuida de CoreID/GameSystem/Gradle compartilhados. Não deixar todos editarem os mesmos arquivos ou publicarem versões. Paralelizar leituras/pesquisa; coordenar alterações dependentes e uso exclusivo da TV durante medições.

Antes de iniciar, registrar status Git/HEAD e trabalho local. Usar branch `codex/`/worktree isolada quando ajudar, sem descartar modificações existentes. Este MD não autoriza incorporar indiscriminadamente trabalho alheio em um commit.

## 9. Plano de execução com decisões verificáveis

1. **Inventário e baseline:** capturar fontes/ELFs/ABIs/opções efetivas dos três núcleos; confirmar acesso à TV e jogos fornecidos. Preparar cenários reproduzíveis antes de otimizar.
2. **Prova mínima da base:** compilar candidato ARM32 e fazer init/load/run/unload, GLES, áudio, SRAM e estado com fixtures próprias. Demonstrar execução JIT e registrar hashes. Um probe de inicialização não encerra esta etapa.
3. **Escolha da arquitetura:** comparar Next/GLideN64, ParaLLEl/legados e candidato sob condições iguais. Registrar base escolhida, tradeoffs, alternativas rejeitadas e razão. Mudança de arquitetura deve ter evidência, não preferência por novidade.
4. **Melhorias incrementais:** uma hipótese por experimento; baseline e candidato na mesma cena. Reverter mudanças sem ganho ou com regressão visual/timing/saves. Tentar primeiro reduzir trabalho redundante sem mudar resultado.
5. **Integração opcional:** catálogo/configurações/build/saves/controles/indisponibilidade por ABI. Defaults atuais permanecem.
6. **Validação longa e revisão:** repetir na TCL, medir aquecimento, revisar independente e listar pendências por jogo. Produzir APK de teste com assinatura/pacote existentes e fonte correspondente. Publicação só mediante pedido aplicável.

Não interromper toda a tarefa se o ganho for pequeno: entregar o candidato opcional, os dados e o diagnóstico. Também não chamar a otimização de bem-sucedida se ela não superar a melhor alternativa equivalente. Se houver um impedimento real de integração/execução, entregar a causa e o checkpoint revisável, sem mascará-lo como concluído.

## 10. Matriz de jogos e protocolo de medição

Confirmar prioridades e ROMs disponíveis com o usuário; não presumir posse nem baixar ROMs como parte da pesquisa. Exemplos para construir a matriz, não jogos já testados:

| Grupo | Exemplos de investigação | Cenas/efeitos a conferir |
| --- | --- | --- |
| Base | Super Mario 64 | Movimentação, transparências, entrada em fases e transições |
| Corrida | Mario Kart 64 / F-Zero X | Corrida com adversários, efeitos, espelho/monitor quando aplicável e tela dividida |
| Menus/estado | Ocarina of Time / Majora's Mask | Pausa/equipamento/mapas repetidos, transições, salvamento |
| Framebuffer | Paper Mario | Menus, transições e efeitos de papel |
| Carga elevada | GoldenEye / Perfect Dark / Banjo-Tooie | Gameplay real, inimigos/efeitos e cenas exigentes |
| Compatibilidade especial | Rogue Squadron / Resident Evil 2 / jogos de microcódigo distinto | Microcódigo, vídeo e modos de resolução; limite explícito se não suportado |

Para cada execução registrar hash/edição/região da ROM, revisão do core, perfil, TODAS as opções efetivas, cena/roteiro de entrada, resolução interna/saída, temperatura/frequência disponíveis e método de captura. Estados são produzidos separadamente por core; não compartilhar binários incompatíveis para tentar igualar cenas.

Protocolo inicial proposto: aquecimento de 2 minutos; cena de 3–5 minutos; pelo menos três repetições alternando ordem dos candidatos; sessão sustentada de 20–30 minutos nos prioritários. Ajustar se a cena exigir, mantendo condições comparáveis. Coleta pesada/captura deve ser separada do benchmark leve para medir seu próprio custo.

Métricas mínimas: velocidade emulada relativa ao relógio de referência da região, VI/s, quadros únicos e apresentados, p50/p95/p99 dos tempos relevantes, pausas longas, underruns de áudio, PSS/RSS e crashes. Explicar como cada contador é obtido e a carga que adiciona. Não inferir velocidade só de gfxinfo ou FPS da superfície Android.

Comparar também, se viável, uma execução standalone da **mesma revisão/configuração** para separar core e frontend. Outro emulador Android pode ajudar a localizar diferenças, mas uma revisão/renderer diferente não é comparação causal de overhead.

Critérios iniciais propostos, a calibrar com a instrumentação:

- Meta de velocidade média próxima de 100% (por exemplo 98–102% em janela longa), sem acelerar artificialmente o relógio ou depender de áudio silenciado. Relatar distribuição e trechos abaixo da meta; média sozinha não aprova.
- Cadência avaliada segundo a taxa original/cena e região. Desacelerações reais do console não são automaticamente defeito do emulador; melhorias sobre elas são opções separadas.
- Zero crash/ANR, corrupção de save ou defeito visual crítico nos cenários aprovados; áudio ouvido e não apenas buffer não nulo. Registrar duração e cobertura, sem transformar amostra em garantia universal.
- Ganho só anunciado quando maior que a variação das repetições e sem regressão relevante de fidelidade, latência ou consumo. Se ambos já sustentam velocidade integral, avaliar estabilidade/folga/energia em vez de FPS ilimitado.
- Roundtrip de estado/SRAM/Paks, reinício frio, pausa/retomada, troca/perda de contexto, retorno à biblioteca e falhas de armazenamento cobertos.
- Para fidelidade visual, usar cenas equivalentes e referência apropriada (captura de console ou renderizador de referência); comparar considerando região, timing, VI e filtragem. Não exigir pixel idêntico entre backends diferentes sem justificar a referência.

Frameskip não é prova de velocidade integral ou fluidez. Default fiel sem frameskip; qualquer opção posterior deve ter limites, escopo explícito e resultado medido. Não remover o áudio para melhorar o número.

## 11. Entregáveis obrigatórios

- Documento de arquitetura/decisão com candidatos, commits, plugins realmente usados e diferenças em relação ao upstream.
- Fonte correspondente reproduzível, scripts de build, patches, licenças e manifesto dos binários.
- Núcleo adicional selecionável na TV e celular compatíveis, opções/reset integrados e testes da precedência manual.
- Fixtures de CPU/JIT/graphics/lifecycle/persistência e testes de integração proporcionais às mudanças; executar verificações existentes afetadas e lint, sem relaxar assertivas para aprovar.
- Relatório de desempenho com dados brutos, scripts/roteiros e comparação justa; tabela por jogo: aprovado, limitado, incompatível ou não testado.
- Revisão independente dos caminhos JIT, callback/contexto, persistência e afirmações de desempenho.
- APK de teste e instruções de rollback para o core anterior; nenhuma limpeza de dados para instalar. Não elevar versionCode/publicar sem coordenar versões com outras sessões.
- Diagnóstico final distinguindo **medido na TCL**, **medido em outro aparelho**, **inferência** e **pendente**. Se a TCL não estiver disponível, “otimizado para a TCL” permanece objetivo, não conclusão.

## 12. Fontes primárias e leituras de partida

Todas consultadas em 10/12/2026; fixar revisões durante a implementação e conferir se a documentação corresponde ao binário usado.

- **S1:** [Libretro — Mupen64Plus-Next, opções e framebuffer](https://docs.libretro.com/library/mupen64plus/).
- **S2:** [Mupen64Plus-Next — fonte e receitas](https://github.com/libretro/mupen64plus-libretro-nx).
- **S3:** [Libretro — ParaLLEl N64, renderizadores legados e opções](https://docs.libretro.com/library/parallel_n64/).
- **S4:** [Mupen64Plus Libretro legado](https://github.com/libretro/mupen64plus-libretro) e [Mupen64Plus Core](https://github.com/mupen64plus/mupen64plus-core).
- **S5:** [Mupen64Plus RSP HLE](https://github.com/mupen64plus/mupen64plus-rsp-hle).
- **S6:** [ParaLLEl-RSP](https://github.com/libretro/parallel-rsp).
- **S7:** [Angrylion RDP Plus](https://github.com/ata4/angrylion-rdp-plus).
- **S8:** [ParaLLEl-RDP — objetivos, testes e requisitos](https://github.com/Themaister/parallel-rdp).
- **S9:** [Mupen64Plus Android Edition](https://github.com/mupen64plus-ae/mupen64plus-ae).
- **S10:** [GLideN64 #2760 — Paper Mario, correção confirmada](https://github.com/gonetz/GLideN64/issues/2760).
- **S11:** [GLideN64 #2630 — discussão de desempenho em hardware limitado](https://github.com/gonetz/GLideN64/issues/2630).
- **S12:** [Next #666 — relato de pausa com dynarec em PC](https://github.com/libretro/mupen64plus-libretro-nx/issues/666).
- [GLideN64 upstream](https://github.com/gonetz/GLideN64) e [Rice upstream](https://github.com/mupen64plus/mupen64plus-video-rice).

## 13. Mensagem curta para iniciar a outra sessão

> Leia `AGENTS.md` e `docs/BRIEFING-CORE-N64-ARM32-TCL.md`. Prepare uma equipe real de agentes e execute o projeto descrito: pesquisar, desenvolver e integrar um núcleo N64 ARM32 adicional, fiel e orientado ao desempenho sustentado na minha TCL. Preserve o app e minhas escolhas, com saves isolados. Comece auditando as opções efetivas e medindo os núcleos atuais; confirme execução real do JIT. Depois desenvolva o candidato com fonte reproduzível, testes e revisão independente. Não prometa perfeição universal nem declare ganho sem comparação na TV. Se a TV não estiver disponível, avance no que for possível e registre a validação nela como pendente. Entregue APK de teste e diagnóstico; não publique release sem meu pedido.
