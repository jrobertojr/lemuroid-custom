# Auditoria estática de desempenho — PS1 ARM32

Data:10/12/2026. Escopo autorizado: auditoria somente leitura do código, receita, caches de build e políticas do app. Nenhum fonte, perfil, binário ou arquivo de outro chat foi alterado. A TCL está indisponível por confirmação do usuário; não foram tentadas novas conexões nem usado o Moto como substituto de benchmark da TV.

## Conclusão

**Não há evidência de que o candidato entregue seja o núcleo PS1 mais rápido possível na TCL.** A estrutura tem condições adequadas para ser competitivo: recompiladorAArch32 compilado, fastmemLUT, blocklinking, GLES3 nativo e PGXP desligado. Há também lacunas concretas no build/caminhosARM32 e custos de renderização que precisam ser medidos. Nenhum deles permite deduzir um percentual de ganho ou superar PCSX/Swan/Duck em todos os jogos.

Os testes sintéticos já realizados verificam execução, renderização/callbacks, estado/SRAM e encerramento. Não são usados aqui como benchmark de jogos ou medida de velocidade na TCL. O relato do usuário sobre DuckStation32bits na TV continua uma referência qualitativa sem versão, opções e trecho capturados.

Artefato auditado: `libps1_arm32_experimental_libretro_android.so`, SHA256 `82c37f5d6bc02dbe81367e989d236a69ac5bfda378cae6fd7b47e8689a4280ff`; fonteSwanStation `631f0fb31b809e0f889d7c551fe695788e39c1d3` mais patch `6ca0a4d0bbe22b68dad3ff2ba33cc58492d6e7752c974b583b5d6aecea161f41`. Fontes temporárias em `C:/Temp/ps1a32-20261210/src`; caches em `candidate`; caminhos abaixo referem-se a essa árvore quando começam por `src/`.

## Achados concretos

### 1. Release comO3, mas IPO/ThinLTO desativado por teste incompatível

Evidência: `candidate/build.ninja` contém `-O3 -DNDEBUG`, ARMv7 e `-marm`, sem `-flto`. `config-candidate.log` registra IPO indisponível. Em `candidate/CMakeFiles/CMakeError.log:1–11`, o teste usa `-flto=thin -fuse-ld=gold` e Clang18/NDK27 falha com `invalid linker name ... gold`. A escolha gold vem do módulo Clang do CMake3.22.1 (`Modules/Compiler/Clang.cmake:85`), enquanto o NDK forneceLLD.

Isso é uma lacuna reproduzível de configuração, não demonstra incapacidade do NDK nem problema deO3. Um experimento futuro pode consertar o teste IPO para Android/LLD ou usar CMake compatível, fazer rebuild separado e comparar tamanho, init, correção e execução. Não forçar sucesso de teste nem trocar linker global do app. LTO otimiza códigoC/C++ estático; não reescreve automaticamente o código gerado dinamicamente peloJIT. Mesmo que habilite, o ganho de gameplay pode ser nulo ou negativo; precisa deA/B.

### 2. EspecializaçõesNEON de conversão de imagem excluemAArch32

Evidência: `src/core/gpu_sw.cpp:9–17` inclui intrínsecosSSE sobCPU_X64 eNEON sobCPU_AARCH64. Os ramos vetoriais em `:154`,`:194`,`:244`,`:297` seguem essa distinção. Exemplo concretoRGB565: NEON processa8pixels por vez em `:194–210`, seguido do restante escalar em `:213–214`; ARM32 passa por esse loop escalar, embora a TCL anuncieNEON.

Não se pode concluir que o compilador não vetorize nenhum loop:O3 pode fazê-lo onde legal. O fato auditado é que as especializações explícitas do fonte não atendemAArch32. Há oportunidade para portar operações compatíveis comNEON32 com testes por formato, alinhamento, caudas e ordem debytes. Isso atende conversões do rendererSoftware/caminhos de cópia e não garante benefício no caminhoOpenGL dominante. O PCSX ReARMed possui GPUsoftwareNEON dedicada, diferença arquitetural relevante para a comparação; não é correto prometer que o forkSwan necessariamente venceráPCSX emsoftware.

### 3. OpenGL faz readbackVRAM síncrono para memóriaCPU

Evidência: `src/core/gpu_hw_opengl.cpp:1849–1885`: `ReadVRAM` renderiza a codificação16bits em textura e executa `glReadPixels` diretamente em `m_vram_shadow`. Não há PBO/fence assíncrono nesse trecho. Há PBO/streambuffers em outros caminhos, portanto a afirmação é restrita ao readbackVRAM. Em `:1978–1982`, alguns uploads com wrap/checkmask chegam a readback completo1024×512.

Jogos com framebuffer/efeitos podem forçar esperaCPU/GPU. A presença desse caminho não mede sua frequência nem duração naTCL. A opção `swanstation_GPU_UseSoftwareRendererForReadbacks` (definição `libretro_core_options.h:341`) troca esse custo por renderizaçãoSW paralela e trabalho adicional deCPU; pode melhorar determinados jogos e piorar outros. Não habilitá-la globalmente nem omitir efeitos para obterFPS. Futuro diagnóstico: contadores por chamada/área e duração, correlacionados aos frames lentos, depois comparar opção em um jogo representativo.

### 4. ShaderLazy não significa compilação em segundo plano noOpenGL

Evidência: opção `src/libretro/libretro_core_options.h:707–727` anunciaLazy/background como padrão. A implementação específica `gpu_hw_opengl.cpp:1225–1254` explica que há um único contextoGL no runloopLibretro; nesse backendLazy comporta-se comoDisabled: compila cada combinação na primeira utilização no próprio thread. `Enabled` percorre a matriz de forma síncrona na inicialização. `:1210–1212` abre cache de shaders.

Risco concreto: uma abertura rápida pode transferir custo para travadas durante as primeiras cenas. Cache quente pode esconder isso na segunda repetição. Não prometer compilaçãoGL em segundo plano com base no texto da opção. Comparação útil: cachefrioLazy versusEnabled, depois cachequente de ambos, separando duração de abertura e p95/p99 durante a partida. Resolução/filtro podem provocar outros rebuilds; o menu do app preserva aplicação somente na próxima abertura, mas o custo inicial permanece.

### 5. Render targets de profundidade32bits existem mesmo comPGXP desligado

Evidência: `src/core/gpu_hw_opengl.cpp:1044–1070` alocaVRAMRGBA8, profundidadeGL_DEPTH_COMPONENT32F e textura de leituraRGBA8 nas dimensões1024×512×escala; maisencoding e textura de apresentação. O comentário `:1053–1059` justifica profundidade32bits para suportarPGXP e troca emruntime sem recriar textura. Os perfis do candidato mantêmPGXPfalse e congelam escolhas na abertura.

Apenas os três targets escalados citados somam nominalmente6MiB em1×,24MiB em2×,54MiB em3×, sem contar display/encoding/streambuffers, alinhamento do driver ou amostras extras. São tamanhos calculados dos formatos/dimensões, não RAM/GPUmem medida. A carga em pixels cresce com o quadrado daescala; qualidade2×/3× não é adequada para uma alegação de máximoFPS. Usar profundidade16 apenas quando compatível seria um experimento possível de memória/banda, mas a revisão não confirma equivalência de precisão do ordenamento/máscaras nem que o driverMali se beneficie. Não alterar formato com base apenas no cálculo.

### 6. AArch32 temJIT eLUT, porém nãoMMap64 e preserva caminhos caros

Evidência: `src/core/CMakeLists.txt:138–145` compila geradorAArch32+VIXL comWITH_RECOMPILER; diferentemente dos ramosx64/AArch64, não defineWITH_MMAP_FASTMEM. `libretro_core_options.h:1950–1971` ofereceMMap somente emCPU_X64/CPU_AARCH64; defaultLUT. Em `cpu_recompiler_code_generator_aarch32.cpp:1139–1144`, cada acessoLUT calcula página/offset e carrega ponteiro; `:1171–1180` gera slowmemfallback. `cpu_recompiler_code_generator.cpp:1127–1155` descarrega/invalida registradores nofallback e chama interpretador.

Esses custos são previstos pelo desenho doJIT. Não extrapolar que habilitarMMap porflag em32bits seria seguro: espaço de endereços, pagefault e reescrita exigem implementação/testes. BlockLinking já étrue (`libretro_core_options.h:1937`), ICachefalse e FastmemRewritedefaultfalse. Rewrite é anunciado pelo próprio fonte como potencialsegfault; não é melhoria segura automática. Para otimizar, contar fallback/backpatches por jogo e medir othread de emulação; a simples opçãoRecompiler solicitada não identifica percentual realmente recompilado.

## Comparação dos perfis atuais

| Núcleo | Caminho nos perfis rápidos/Equilibrado | Diferenças que invalidam comparação ingênua |
|---|---|---|
| PS1 ARM32 experimental | Recompiler/OpenGL1×,PGXPfalse,4:3,clock100%; rápidos iguais aoEquilibrado no core | Não implementa atalho de emulação para produzir maisFPS; Qualidade2× eMáxima3× aumentam pixels. Opções manuais vencem tudo |
| SwanStation existente | Recompiler/Software1×/PGXPfalse | Comparar defaults com candidato mistura renderer; ganho aparente não prova otimização dofork. É possível selecionarOpenGL manualmente paraA/B, preservando preferência existente |
| DuckStation legado | Recompiler/Software1×,threadSWtrue/PGXPfalse; widescreen16:9 preservado | OpenGLmanual disponível; widescreen pode mudar trabalho/quadros e deve ser registrado. Não é standalone atual |
| PCSX ReARMed | DRCenabled; rápidos desligamenhancement/reverb/dither e reduzeminterpolação | Pode ganharCPU com custo deáudio/imagem. Equivaler qualidade é necessário para comparar eficiência; não contabilizar remoção deefeitos como otimização sem registrartradeoff |
| BeetlePSX /HW | SWnativo /HWOpenGL1× nos rápidos/Equilibrado | Receita local fixaHAVE_LIGHTREC=0 (`lemuroid-core-psx-n64/tools/build_cores.py:94`): usaCPUinterpretada, mesmoHW. Não confundir aceleraçãoGPU comJITCPU; QualidadeHW2×/Máxima4× |

Referências do app: `Ps1Arm32CoreConfig.kt:32–40`; `preferences/PerformanceProfile.kt:122–129`; `CorePerformancePolicies.kt:15–27`; `PsxN64CoreConfigs.kt:61–83`. As políticas são escolhas de produto/manutenção, não medições. PCs/TVs podem ter resultados diferentes por jogo.

## Prioridade de investigação posterior

1. Antes de mudanças, compararSwan/candidato com opções efetivamente iguais e conteúdo autorizado, capturando renderer/JIT/resolução/clock/áudio/cacheshaders. Separar coste dofrontend de custo docore. Não usar estados entre núcleos para fixartrecho.
2. Resolver a configuraçãoIPO em build separado e validar correção. Medir o peso da conversãoAArch32 antes de portarNEON; ambas são hipóteses pequenas e reversíveis, com potencial de ganho ainda não demonstrado.
3. Instrumentar tempos de readback/compilação de shaders e fallbackJIT. Isso decide se a prioridade éCPU,GPU,driver ou apresentação. Não realizar reescrita total nem ativar hacks perigosos sem esse diagnóstico.
4. Só quando aTCL voltar: fixar baseline/metas, executar repetições comparáveis e sustentação térmica. Confirmar velocidadeemulada, apresentação,p95/áudio/memória separadamente;60imagens/s não é meta universal para jogosnativos30FPS.

Nenhuma configuração nova foi aplicada ao usuário por esta auditoria. Os achados demonstram que há espaço de investigação; não demonstram que todos são gargalos nem que o candidato deve virar padrão.

## Identificação dos artefatos existentes pelo coordenador

O probe de metadados dos ELF ARM32 no Moto retornou SwanStation `1.0.0 631f0fb`, DuckStation `573c837-lemuroid3`, Beetle SW `0.9.44.1 f7878da`, Beetle HW `0.9.44.1-GLES3 f7878da` e candidato `631f0fb-lemuroid-arm32.1`. O Swan existente anuncia, portanto, a **mesma revisão abreviada** usada como base do candidato. Isso torna especialmente inadequado sugerir que o candidato obtém uma base mais nova que o Swan já oferecido. O valor retornado pelo ELF é identificação declarada; não recupera flags, patches nem o commit completo do Buildbot. O candidato possui pin de fonte completo e patch próprio verificáveis; o Swan anterior tem hash do ELF e revisão abreviada declarada. Comparação justa continua exigindo opções iguais e medição; diferenças de ferramenta/build também precisam ser registradas.
