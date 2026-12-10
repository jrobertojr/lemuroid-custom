# Auditoria de desempenho do PS1 ARM32 — 10/12/2026

## Veredito

**O candidato tem recompilador ARM32 funcionando no ensaio, mas não está demonstrado que entregue desempenho máximo ou superior aos outros núcleos na TCL.** Também foram identificadas oportunidades concretas de investigação. Não há base para promovê-lo automaticamente a padrão ou prometer60FPS.

A TV está indisponível, conforme confirmação do usuário nesta auditoria. Não tentamos reconectá-la após essa informação. O MotoG54 conectado permite validar execução de código ARM32, mas sua CPU e GPU PowerVR não representam a TCL/Mali. Nenhum benchmark de jogo, ranking de núcleos ou medição de velocidade/temperatura sustentada foi realizado nesta auditoria.

## Escopo preservado

Auditoria pelo mesmo time real da implementação: pesquisa/código nativo, frontend/perfis e diagnóstico do JIT, com coordenação e conferência dos resultados. Base versionada do app: `d7db6d7`. Há alterações locais externas em UI/Locadora/pasta de ROMs/AGENTS; elas foram preservadas. Não se instalou APK, abriu partida do usuário, alterou perfil, núcleo, moldura, arte, biblioteca, BIOS ou save. A única nova execução em aparelho foi de ferramentas isoladas em `/data/local/tmp`.

O candidato distribuível continua com SHA256 `82c37f5d6bc02dbe81367e989d236a69ac5bfda378cae6fd7b47e8689a4280ff`. Nenhuma otimização experimental foi aplicada ao binário do app. Os testes/lint anteriores estão documentados no [relatório de desenvolvimento](PS1-ARM32-TCL-DEVELOPMENT.md); não foram repetidos como se fossem novos benchmarks desta auditoria.

## O que foi comprovado agora

1. **Execução real de blocos ARM gerados pelo JIT no ensaio.** Uma biblioteca exclusivamente diagnóstica insere uma chamada de contagem no código emitido na entrada de cada bloco. Em cada execução Software/GLES, o contador registrou12.739.571 entradas e3 compilações de blocos durante o programa sintético original. A configuração efetiva coletada era Recompiler/LUT, block linking ativo, PGXP desligado, escala1× e overclock inativo. Isso avança a evidência anterior de apenas solicitar a opçãoRecompiler; não prova a cobertura do JIT ou o desempenho de jogos reais.
2. **O SwanStation existente anuncia a mesma revisão abreviada da base do candidato.** Executamos `retro_get_system_info` nos ELF ARMv7 em processos isolados, usando `tools/core-probe.cpp`, sem carregar conteúdo. Swan existente: `1.0.0 631f0fb`; candidato: `631f0fb-lemuroid-arm32.1`. A revisão informada pelo ELF é uma declaração do binário; não substitui o pin completo/proveniência de fonte. Ainda assim, não há suporte para afirmar que o fork ganhou velocidade por usar uma geração mais nova que esse Swan.
3. Os demais ELF consultados anunciaram DuckStation `573c837-lemuroid3`, BeetlePSX `0.9.44.1 f7878da` e BeetlePSXHW `0.9.44.1-GLES3 f7878da`. Foi identificação de artefatos, sem teste de desempenho ou gameplay desses núcleos.

Biblioteca diagnóstica SHA256 `6cd5c0f059a7ef2ce9803f877a80978bb817f1ebf8cb3bf14aa482a96c89074d`, separada da produção. Evidências em `build/ps1-arm32-audit-20261210/jit-audit.json`, `runtime-software.log` e `runtime-gles3.log`; script em `tools/validation/ps1-arm32-audit/run_jit_audit.py`. A chamada adicional em cada bloco altera custo, tamanho e salvamento de registradores: **essa variante não pode ser usada para comparar FPS ou tempo**. As contagens não são frames, instruções nem porcentagem de tempo recompilado. O campo de renderer nas configurações é a preferência armazenada; o caminho real Software/GLES é identificado pelo callback de vídeo do ensaio.

## Por que os padrões não permitem um ranking justo

| Núcleo | Configuração relevante no app | Limite da comparação |
| --- | --- | --- |
| Novo PS1 ARM32 | JIT + OpenGL,1× nos três níveis intermediário/rápidos | Mesma família/base declarada do Swan; correções nativas são de integração/estabilidade, sem aceleração comprovada do emulador |
| SwanStation existente | JIT + Software1× | Comparar diretamente com o novo mistura rendererCPU/GPU; é necessário comparar opções iguais também |
| PCSX ReARMed | Dynarec e caminho softwareNEON; perfis rápidos reduzem áudio/efeitos | Pode ter menor custo em determinados jogos, mas reverb/dither/interpolação precisam ser equivalentes ou ter a diferença registrada |
| DuckStation legado | JIT + Software1× por padrão, OpenGL manual; widescreen padrão existente | Não representa o standalone relatado pelo usuário; proporção/widescreen e renderer alteram a comparação |
| BeetlePSX /HW | CPU interpretada nesta receita; HW acelera GPU com GLES | GPU por hardware não significa JIT deCPU; sem medir não há colocação num ranking |

Os perfis Desempenho Máximo, Desempenho e Equilibrado do candidato usam os mesmos parâmetros do core. Há diferenças de apresentação/áudio do frontend entre perfis, mas o nome “Máximo” não comprova que todas as otimizações possíveis foram implementadas. Qualidade2× e Qualidade Máxima3× ampliam a carga em pixels; não são a configuração para testar a maior margem de velocidade. Opções manuais continuam vencendo os perfis.

## Oportunidades encontradas e próximos experimentos

| Achado | Implicação | Experimento justificado |
| --- | --- | --- |
| Release/O3 ativo, LTO/IPO desligado por teste que tenta linker`gold` incompatível com esse NDK | Há um problema concreto no teste de capacidade da configuração; não é prova de lentidão do binário | Build separado com teste IPO/LLD corrigido; comparar correção, tamanho e execução antes de adotar. LTO não otimiza automaticamente o código emitido peloJIT |
| Especializações explícitas NEON de conversão de imagem atendemAArch64, nãoAArch32 | Parte do software/conversão passa pelos loops genéricos;O3 ainda pode autovetorizar | Medir participação dessas conversões e testar um portNEON32 com equivalência de pixels/caudas/alinhamento |
| `ReadVRAM` OpenGL usa `glReadPixels` síncrono | Efeitos e framebuffer podem impor esperaCPU/GPU | Medir número/área/tempo por jogo; comparar renderizaçãoSW de readbacks separadamente, sem ativá-la globalmente |
| ShaderLazy no OpenGL compila combinações na primeira utilização no thread do runloop | Cache frio pode gerar travadas iniciais; não há backgroundGL garantido pelo rótulo | Separar cache frio/quente e comparar pré-compilação com tempo de abertura e p95/p99 da partida |
| TargetsGPU e resolução escalam custo de memória/pixels | Em1× há menor orçamento;2×/3× elevam muito o custo | Confirmar render targets/uso de memória naTCL; não reduzir precisão de profundidade sem testes visuais/correção |
| FastmemARM32 éLUT; MMap não está implementado nesse caminho | Habilitar uma flag não cria suporteMMap seguro em32bits | Medir slowmem/fallbacks/JIT por jogo antes de alterar arquitetura |

Detalhes com linhas e cálculos: [auditoria estática](PS1-ARM32-PERFORMANCE-STATIC-AUDIT.md). A análise do frontend/perfis está em [auditoria do frontend](PS1-ARM32-FRONTEND-AUDIT.md). Nenhuma oportunidade acima recebeu promessa de ganho ou foi aplicada silenciosamente ao app.

## O que falta para decidir qual é melhor na TCL

Quando o aparelho estiver disponível, começar com um jogo/trecho autorizado,1× nativa, clock original, opções efetivamente registradas e renderer comparável. Comparar candidato e Swan em opções iguais, depois PCSX/Duck e o standalone identificado. Usar um cenário2D, um3D e um com readbacks/efeitos, aprofundando apenas os candidatos relevantes. Fixar metas depois do baseline; alternar ordem, separar cache frio/quente e execução sustentada.

Medir velocidade emulada, apresentação/duplicação, p95/p99, underruns e áudio audível, memória, frequência/temperatura acessíveis. Só então atribuir ganho a build/código/frontend e escolher defaults ou opções por jogo. Jogos nativos30FPS não precisam produzir60imagens distintas para estar em velocidade integral. O protocolo completo permanece em [pesquisa da base](PS1-ARM32-BASE-RESEARCH.md).

**Decisão desta auditoria:** manter o candidato experimental e as escolhas atuais. O JIT foi demonstrado no ensaio; existem hipóteses concretas de melhoria, mas a superioridade na TV e o desempenho máximo permanecem sem medição.
