# Cinco perfis de emulação — 30/11/2026

## Referência publicada antes da implementação

Pedido do usuário: registrar o sistema atual antes da mudança. Commit `457bae9e916e20ad8353b66e088c50a63874feaf`, publicado na branch existente, e release [VideoGame 1.17.1](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.1), marcada como latest. Inclui APKs FreeDynamicDebug ARMv7/ARM64 e SHA256SUMS. versionCode 253; pacote/assinatura debug anteriores mantidos. Nesta referência passaram 99 testes JVM, oito Node e lint sem erros/47 avisos; os dois APKs tiveram ABI, versão e assinatura conferidos. Nenhum dos cinco perfis novos está nessa release.

## Implementação

Nova versão local 1.17.2-DEBUG/código 254, ainda sem release pública. Os valores persistidos `quality`, `balanced`, `performance` e seus ordinais foram preservados. Acrescentados `quality_max` e `performance_max`; ordem visual separada dos ordinais. Configurações globais, por sistema e por jogo têm os mesmos cinco níveis em mobile/TV e ajuda com as diferenças. Mudar o modo não altera a sessão em andamento; vale na próxima abertura.

| Perfil | Apresentação do app | Núcleos compatíveis |
|---|---|---|
| Qualidade máxima | HD CUT3; fallback já existente para CUT em GLES antigo | N64/PSP 3×; PS1 PCSX/NooDS limitados a 2× reais |
| Qualidade | HD CUT2 | N64/PSP 2×; PCSX/NooDS 2× |
| Equilibrado | HD desligado, filtro sharp, sem efeito CRT/LCD automático | Resolução interna nativa por padrão, áudio original quando disponível |
| Desempenho | HD desligado e shader simples smooth anterior | Resolução nativa, opções leves existentes; mantém frameskip 2 histórico do DeSmuME |
| Desempenho máximo | Shader simples; em núcleos 2D da lista permitida, superfície final proporcional até 1280×720 ou 720×1280 | Simplifica processamento opcional adicional quando a API do núcleo oferece isso, como interpolação PS1; não aumenta frameskip fixo |

Os filtros do app não aumentam a geometria interna nem criam detalhe que não existe na imagem original. Nem todo núcleo oferece cinco resoluções ou cinco custos diferentes. DSperate continua em resolução nativa e full-frame/JIT; não recebeu opção HD fictícia. DeSmuME 2015 continua nativo nos dois níveis de qualidade nesta etapa, sem ativar um renderizador novo não homologado. SwanStation permanece Software/1×, sem ativação automática de OpenGL/Vulkan/PGXP.

Os controles globais antigos de HD/qualidade de HD/filtro foram retirados da UI para evitar dois controles contraditórios; os valores antigos permanecem armazenados. As opções manuais específicas de núcleo continuam tendo prioridade sobre o perfil, inclusive resolução e frameskip. Portanto, ajustes manuais podem aproximar ou igualar os resultados de dois perfis. O Equilibrado representa configuração nativa por padrão, não uma garantia de identidade com todo console/revisão física.

## Fidelidade e compatibilidade

- Equilibrado corrige SNES9x para interpolação gaussian original e Genesis Plus GX para MAME/filtro desativado, em vez das melhorias de áudio dos modos superiores.
- Equilibrado do DeSmuME/2015 não descarta quadros por perfil. O Desempenho histórico continua em 2; não houve restauração global de escolhas manuais antigas da TV.
- Equilibrado e os dois níveis de qualidade restauram framebuffer, cópias de cor Async e profundidade Software no Mupen GLES3. Os defaults antigos do app desativavam esses efeitos em ARM32. Isto pode aumentar o custo desses três níveis; os dois perfis rápidos conservam o legado ARM32. Essa conservação não garante ausência de defeitos gráficos em jogos dependentes desses efeitos.
- Lazy texture caching do PSP foi desligado em todos os níveis para evitar o hack conhecido de texto. Isso é uma mudança de compatibilidade inclusive no Desempenho anterior; não se promete FPS idêntico ao APK de referência em todo jogo.
- Não introduzidos underclock/overclock, novo limitador, frameskip fixo adicional, ARM7 HLE, hacks de resolução PS1 ou desligamento adicional de framebuffer para ganhar velocidade. Opções manuais continuam prevalecendo.
- Núcleos não são trocados automaticamente ao selecionar os extremos. A lista já contém alternativas rápidas/de precisão; elas continuam como escolhas explícitas por jogo/sistema, evitando troca de ROMset, BIOS ou formato/estado de save por um gesto de desempenho.

Critérios automáticos de hardware preservados: 32 bits/pouca RAM → Desempenho; TV/RAM intermediária/até quatro CPUs → Equilibrado; demais → Qualidade. Extremos novos são manuais. Essa detecção inicial não é ajuste dinâmico durante a partida.

## Superfície do Desempenho máximo

`GameSurfaceBudget` reduz somente o buffer de saída GL em núcleos 2D de software da lista explícita: famílias NES, SNES, Mega Drive/Master System/Game Gear, GB/GBC e GBA. Nunca amplia uma superfície menor, mantém o aspecto até o arredondamento de um pixel e não altera o layout/controles/molduras Compose. Touch continua em coordenadas normalizadas da View.

NDS, PS1, N64, PSP, 3DS, Arcade e DOS ficaram fora dessa redução, por exigirem validação própria de toque/layout ou framebuffer/renderizador. A redução pode ajudar um gargalo de preenchimento GPU, mas não resolve um núcleo limitado pela CPU e não comprova ganho de FPS sem medição. Recriação de Surface/EGL, rotação e retomada ainda exigem conferência em aparelho antes de uma publicação definitiva destes perfis.

Mídias/vinil continuam girando nos cinco modos. Choreographer/lifecycle, geometria/arte, limites de cache por hardware e molduras independentes foram mantidos. Solicitações de giro 60/30/20/15 Hz não são FPS medidos. Não houve alteração de clock/velocidade de emulação para obter diferenças visuais.

## Evidência e limites

Os relatórios finais de build/testes/lint ficam em `build/five-profiles-20261130`, com APKs por ABI. A primeira rodada encontrou um teste legado que ainda esperava frameskip 1 no Equilibrado/2015; corrigida a expectativa para 0, mantendo a asserção de 2 no Desempenho. Os testes cobrem persistência/ordinais antigos, herança, precedência manual, diferenças de resolução, efeitos de framebuffer ARM32, política de shaders, limites de buffer e exclusão de núcleos de hardware/NDS.

O telefone Moto G54 deixou de aparecer no ADB antes da instalação. O usuário pediu continuar sem o telefone. O único dispositivo então visível era um Quest 2 sem o app; ele não recebeu instalação nem alteração. Logo, **a versão 1.17.2 não foi instalada no celular nesta rodada; não há conferência visual, áudio audível, gameplay ou medição comparativa de fluidez dos cinco níveis**. TV indisponível também. Não se afirma ausência de bugs gráficos nem velocidade integral em todos os jogos.

Foi preparado e compilado um APK de instrumentação isolado, `tools/validation/performance-profiles`, usando ROMs já no cache e diretórios de SRAM/estado isolados, sem GameLoader/GameService nem escrita de preferências. Ele ainda não foi executado: serve para futura conferência dos shaders, imagem não vazia, pausa/retorno, estado salva/restaura e buffer real no dispositivo.

Alterações de notificação de atualização e demora ao sair dos jogos, feitas em outro trabalho e confirmadas pelo usuário, foram preservadas. Os checks finais usam o working tree integrado; não atribuir essas alterações à revisão dos perfis.

## Fontes técnicas

Valores conferidos contra headers/binaries locais em `build/profile-audit` e fontes versionadas dos módulos NDS; fontes locais prevalecem sobre docs atuais para a versão distribuída. Referências primárias consultadas: [PCSX ReARMed](https://docs.libretro.com/library/pcsx_rearmed/), [Mupen64Plus Next](https://docs.libretro.com/library/mupen64plus/), [PPSSPP](https://docs.libretro.com/library/ppsspp/), [PPSSPP upstream](https://www.ppsspp.org/docs/settings/graphics/) e [SurfaceHolder](https://developer.android.com/reference/android/view/SurfaceHolder#setFixedSize(int,%20int)).

## Resultado dos checks finais

Working tree integrado: build ARM64/testes/lint aprovado em 4 min 41 s; build ARMv7 aprovado em 46 s. **121 testes JVM**, zero falhas/erros/ignorados. Lint: zero erros e 47 avisos (sem nova supressão/baseline); corrigidos os avisos de concatenação introduzidos pela ajuda dos perfis. Recursos XML parseados e arrays dos cinco modos alinhados. Revisão independente de persistência, UI, freeze do perfil e superfície não encontrou bloqueador estático.

APKs FreeDynamicDebug/código254, ambos com pacote com.swordfish.lemuroid.debug e certificado debug anterior conferidos. ZIP/CRC íntegros; 27 bibliotecas nativas e somente a ABI indicada em cada arquivo:

- ARM64: 91.577.196 bytes; SHA256 a07726ed1be4365a00d3748c9beb25c5fa857dd80e916241365b997fa01f4790.
- ARMv7: 83.701.146 bytes; SHA256 ff7bb8a10b8389b71d3b8edf4c02c1cd9a8dc606197d3377e8bac0c858d692fc.

APKs, checksums, logs, assinatura e validation.json em build/five-profiles-20261130. Fonte da implementação permanece no working tree; somente o snapshot anterior foi commitado/publicado. A release pública latest continua v1.17.1. Nenhuma instalação/execução desta nova versão foi realizada, por orientação do usuário de continuar sem o telefone. A versão local inclui também as alterações externas de atualização/saída, preservadas e compiladas na integração.
