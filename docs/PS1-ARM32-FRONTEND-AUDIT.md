# Auditoria do frontend e perfis PS1 ARM32

Data: 10/12/2026. Auditoria somente de leitura de código, no HEAD `d7db6d7635d1d5f06788f6c85fe29816987d19dc`. Havia WIP de outro chat em interface, pastas e Locadora; nenhum desses arquivos foi editado por esta auditoria. Único entregável novo desta tarefa: este relatório.

## Conclusão

O candidato e os cinco núcleos existentes **não fazem o mesmo trabalho com o mesmo nome de perfil**. No Máximo Desempenho, o candidato solicita OpenGL nativo; SwanStation e DuckStation solicitam Software nativo; PCSX ReARMed reduz também interpolação/reverb/dithering. Uma diferença observada entre esses presets não isola o efeito das alterações nativas do candidato.

O frontend rápido já usa uma passagem simples de apresentação e não impõe teto de 720p a nenhum PS1. O caminho hardware evita o upload de uma imagem de CPU a cada quadro no renderer do frontend, mas continua com FBO e apresentação por shader. Isso é uma diferença de arquitetura verificável; a magnitude do custo ou benefício na Mali-G57 da TCL permanece desconhecida.

A TCL está indisponível nesta etapa. Não foram executados jogos, áudio audível, medidas de GPU, temperatura, p95 ou comparação sustentada neste trabalho. As oportunidades abaixo são hipóteses para medição, não ganhos demonstrados.

## Fontes e limites

O app declara LibretroDroid `0.14.0` em `buildSrc/src/main/java/deps.kt:26` e o usa em `lemuroid-app/build.gradle.kts:225`. Foi inspecionado o cache de fonte já existente em `C:/Temp/lemuroid-psx-n64-20261210/libretrodroid`: tag `0.14.0`, commit `8835c3098514390a271e36983957f7bb5f40abf1`. Não houve alteração ou recompilação desse frontend.

O AAR Gradle disponível, `LibretroDroid-0.14.0.aar`, tem SHA256 `cd987ed8d0e2af1410b1ad81f53df2163339e3ae4105b8906a7fdc314998b414`. O tag é a referência de fonte correspondente à dependência declarada; esta auditoria não refez um build reprodutível do AAR para demonstrar identidade binária de todos os seus componentes.

Nos apontamentos abaixo, `LD/` significa `libretrodroid/src/main/` dentro desse checkout, identificável no [commit primário do LibretroDroid](https://github.com/Swordfish90/LibretroDroid/tree/8835c3098514390a271e36983957f7bb5f40abf1). Os demais caminhos são relativos à raiz do aplicativo. Os números de linha descrevem o estado auditado e podem mudar com WIP posterior.

## Matriz estática de comparabilidade

Valores são **solicitados pelo app antes da mesclagem manual**; não são prova de que um core executou efetivamente JIT, renderer ou efeito durante uma partida.

| Núcleo | Máximo Desempenho solicitado | Qualidade / Máxima Qualidade | Observações que afetam comparação |
| --- | --- | --- | --- |
| PCSX ReARMed | DRC enabled; enhancement NEON disabled; interpolação SPU off; reverb/dithering disabled | enhancement enabled; interpolação gaussian; reverb/dithering enabled | A redução de áudio/efeitos é diferente dos demais. O `drc=disabled` da configuração base é vencido pelo perfil, salvo override manual. |
| SwanStation existente | Recompiler; Software; escala1; PGXP false | Mesmas quatro opções do core | `skipDuplicateFrames` herda true; VFS permitido. |
| Beetle PSX | Resolução1x nativa | Continua1x nativa | Software; a política não solicita recompilador/Lightrec. Não inferir JIT só por perfil rápido. |
| Beetle PSX HW | hardware_gl; resolução1x nativa | 2x / 4x | Carga gráfica diferente do Beetle software e do candidato Máxima3x. |
| DuckStation legado | Recompiler; Software; resolução1; UseThread true; PGXP false | Mesmas opções do core | Widescreen true e16:9 são defaults preservados; não é o DuckStation standalone atual. Sem VFS no catálogo. |
| PS1 ARM32 — Experimental | Recompiler; OpenGL; resolução1; PGXP false; widescreen false;4:3; CPU100 | OpenGL2x /3x | Rápidos e Equilibrado usam a mesma política de core por falta de evidência para hacks adicionais; namespace de preferências próprio. |

Fontes: `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/preferences/CorePerformancePolicies.kt:15`, `PerformanceProfile.kt:122`, `library/PsxN64CoreConfigs.kt:60`, `library/Ps1Arm32CoreConfig.kt:30`, `library/GameSystem.kt:755` e `:1501`. O `skipDuplicateFrames=true` de Swan vem do default em `library/SystemCoreConfig.kt:19`; candidato, PCSX, Beetle e Duck o explicitam false. Esse flag elimina **redesenho de imagem inalterada** no frontend; não equivale a frameskip de emulação.

A precedência efetiva permanece defaults → perfil → manual em `core/CoreVariablesManager.kt:73`. O candidato ignora fallback legado compartilhado e lê `cv_psx_extra_PS1_ARM32_EXPERIMENTAL__...` em `:55`. Portanto o protocolo de comparação precisa registrar as opções finais efetivas, não apenas o perfil. A seleção de perfil por jogo/sistema/geral também precisa ser registrada.

## Resolução interna, shader e superfície são três custos distintos

`lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/game/GameRenderingPolicy.kt:14` aplica smooth/HDoff nos dois rápidos, sharp/HDoff no Equilibrado, CUT2 na Qualidade e CUT3 na Máxima Qualidade. `ShaderChooser.kt:26` usa HD antes do filtro textual. O fallback CRT de PSX não é usado pelos perfis atuais que nomeiam seu filtro explicitamente.

No frontend inspecionado, smooth/Default e sharp têm uma passagem (`LD/cpp/shadermanager.cpp:1533`); CUT2 tem duas (`:1558`) e CUT3 três (`:1579`). Os FBOs intermediários acompanham dimensões da imagem recebida (`LD/cpp/renderers/es3/es3utils.cpp:102`); a última passagem usa as dimensões de superfície/layout (`LD/cpp/video.cpp:166`). Assim, upscale interno2x/3x/4x aumenta também o tamanho potencial dos intermediários do pós-processamento. Não tratar o número de passagens como medida suficiente de tempoGPU.

Todos os núcleos PS1 ficam fora da allowlist de `GameSurfaceBudget.kt:14`; o teto1280×720 só se aplica a outros cores2D software no Máximo Desempenho. `GameViewModelRetroGameView.kt:224` chama o budget para todos, mas PS1 retorna sem alterar a superfície. A tela física4K/override1080p da TCL não informa automaticamente o buffer EGL efetivo da partida.

Hipótese mensurável: se a apresentação for limitada por fill-rate, uma superfície menor pode reduzir custo final sem alterar a resolução emulada. Isso requer experimento isolado e medição na TCL, preservando moldura, layout e coordenadas; **não é recomendação de inserir PS1 automaticamente na allowlist**. Reduzir resolução interna é outro experimento e pode afetar imagem e readbacks do core.

## Uploads, FBOs e cópias

No software GLES3, `LD/cpp/renderers/es3/imagerendereres3.cpp:29` recebe o buffer do core, configura pitch/row length e faz `glTexSubImage2D` (`:43`). A conversão de0RGB1555 é condicional; não foi demonstrado que todos os PS1 usem esse formato. Textura/intermediários são reinicializados quando dimensões ou shader mudam (`:35`, `:52`), não indiscriminadamente por quadro.

O hardware usa `FramebufferRenderer`: `LD/cpp/renderers/es3/framebufferrenderer.cpp:49` cria FBO/textura e o frontend amostra essa textura para apresentação. Não há upload de imagemCPU nesse método. A busca `rg glReadPixels` em todo `LD/cpp` não encontrou readbackGPU→CPU na camada frontend inspecionada. Isso **não exclui readbacks dentro do núcleo**, efeitos de framebuffer do PS1 ou sincronizações implícitas do driver. O readback e a composição próprios do core precisam de instrumentação separada.

O frontend recompila seu programa somente quando a configuração de shader difere (`LD/cpp/video.cpp:102`). Cenas lentas após aquecimento não devem ser automaticamente atribuídas a recompilação contínua desse shader. Cache frio, criação de programas do core e mudanças reais de resolução seguem cenários separados.

A captura de prévia usa PixelCopy e redimensionamento em `retrograde-util/src/main/java/com/swordfish/lemuroid/common/graphics/GLSurfaceViewUtils.kt:24`; o gatilho em `GameViewModelSaves.kt:53` ocorre no salvamento manual de slot. Não foi encontrado loop de captura de screenshot no frontend de gameplay. Saves/state serialization usam cópias e o lock do core, porém são eventos a marcar fora da janela sustentada de benchmark, não prova de cópia custosa por quadro.

## Pacing e definição de FPS

`LD/java/com/swordfish/libretrodroid/GLRetroView.kt:319` chama `LibretroDroid.step` em `onDrawFrame` e emite **um** `FrameRendered` após esse step. `LD/cpp/libretrodroid.cpp:446` pode executar até duas chamadas `retro_run` por step quando o sincronizador pede recuperação, multiplicadas por `frameSpeed`. Esse limite pode não recuperar todo atraso de uma máquina muito lenta; é política compartilhada e não foi alterada nesta tarefa.

`LD/cpp/fpssync.cpp:39` usa vsync quando a diferença absoluta entre refresh do conteúdo e da tela é inferior a5Hz (`fpssync.h:43`); caso contrário usa relógio/espera. A taxa de display vem de `defaultDisplay.refreshRate` (`GLRetroView.kt:125`). PAL50Hz, conteúdo próximo60Hz e refresh real da TV precisam de registros distintos. Não modificar a tolerância às cegas: há também ajuste da taxa de entrada de áudio em `libretrodroid.cpp:608`.

No hardware, `handleVideoRefresh` desenha dentro do callback (`LD/cpp/libretrodroid.cpp:526`; `framebufferrenderer.cpp:83`). No software, `step` apresenta após terminar suas chamadas `retro_run`. Logo um step de recuperação com duas chamadas pode fazer duas passagens de apresentação do hardware, mas apenas uma apresentação final do software. O custo adicional é uma hipótese de investigação; adiar o desenhohardware exige validar framebuffer/contexto e vida útil da textura, não simplesmente apagar callbacks.

Conclusão de instrumentação: contar `FrameRendered`, SurfaceFlinger ou callbacks de vídeo isoladamente não mede velocidade emulada. Registrar separadamente `retro_run` concluídos, tempo emulado, frames novos/duplicados, frames apresentados e intervalos de apresentação/p95. Jogos nativos30fps podem executar em velocidade correta sem60 imagens diferentes.

## Áudio e I/O

A opção frontend low-latency só é solicitada em perfis de qualidade e quando habilitada pelo usuário (`GameViewModelRetroGameView.kt:140`). Nos rápidos, essa solicitação fica false. `LD/cpp/audio.cpp:68` ainda condiciona o modo low-latency à recomendaçãoAAudio. O áudio permanece habilitado; a política não silencia o candidato para aparentar ganho.

O frontend cria Oboe/FIFO/buffer temporário na inicialização (`LD/cpp/audio.cpp:35`), escreve no FIFO (`:100`) e usa resampler linear com controle dinâmico da ocupação (`:108`, `audio.h:73`). Nesta camada não foi encontrada alocação explícita de buffer de áudio a cada callback. Há ainda uma unidade a verificar no diagnóstico: `audio.cpp:109` passa `0.001 * numFrames` como dt do controlador, em vez de um intervalo explicitamente derivado de frames/sampleRate. Isso sugere investigar a escala do integrador com a taxa de saída real; não demonstra defeito audível e não autoriza mudar seus coeficientes sem teste. Falta telemetria de XRuns, leituras/escritas parciais e tempo de callback: ouvir áudio uma vez não prova estabilidade sustentada. Os retornos do FIFO não são usados para uma métrica pública nessa implementação, portanto adicionar contadores de diagnóstico é oportunidade antes de otimizar.

`GameLoader.kt:107` ativa VFS somente se o core permite **e** directLoad estiver habilitado. Candidato/Swan/Beetle/PCSX permitem; Duck não. Em SAF, `storage/local/StorageAccessFrameworkProvider.kt:136` escolhe descritores virtuais; sem VFS, prepara arquivos padrão/cache (`:141`, `:199`, `:221`). Esses arquivos estavam em WIP externo durante a auditoria; as linhas descrevem o estado lido, sem reivindicar revisão completa desse trabalho.

O VFS nativo abreFD comdup/fdopen (`LD/cpp/vfs/vfs.cpp:122`) e delega leitura à implementaçãoC; a interface virtual não implica cópiaJNI por cada setor. Para `need_fullpath`, `libretrodroid.cpp:312` e `:366` passam path/VFS ao core em vez de ler o disco inteiro como bytes. Para arquivos locais, `LocalStorageProvider.kt:118` retorna caminhos padrão independentemente de allowVirtualFiles. Assim **ROM no pendrive não prova leituraUSB durante gameplay**: registrar RomFiles.Standard/Virtual e localização efetiva é necessário. Distinguir custo de cópia inicial, cache frio, CHD descompressão e seeks sustentados.

## Próximas medições recomendadas, sem mudanças de produção

1. Triagem de produto: mesmo jogo/região/trecho autorizado em Máximo Desempenho, com áudio, perfil efetivo/opções/log do renderer e superfície registrados. Explicar que PCSX reduz alguns efeitos nesse perfil.
2. Comparação de base: Swan e candidato no mesmo renderer, escala1,4:3, PGXPoff, clocks originais, mesmos efeitos/áudio e sem overrides herdados. Conferir JIT efetivo; o nome Recompiler sozinho não o prova.
3. Isolar frontend: mesma revisão/core/opções, medir software upload versus hardwareFBO, custo das passagensGPU e tempo de `retro_run`, sem desligar áudio ou efeitos necessários.
4. Só depois investigar saída duplicada em recuperação, superfície final e latência de áudio, uma hipótese por experimento. Manter imagem correta, saves seguros e velocidade original como critérios.
5. Não otimizar por nome de preset ou porcentagem de CPU isolada. Sem TCL, um resultadoMoto ou probe sem limitador fica identificado como integração/capacidade do outro aparelho; a meta sustentada na Mali/TCL continua pendente.

Não foi alterada política de perfil, molduras, arte, núcleo padrão, UI ou comportamento de apresentação nesta auditoria.
