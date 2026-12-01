# VideoGame 1.17.4 — evidências de release

## Escopo e identidade

Polimento de Jogar, Locadora e Multiplayer e ícone Android original em pixelart. Detalhes e limites em [UI-POLISH-2026-12-01.md](UI-POLISH-2026-12-01.md). Publicação solicitada pelo usuário após os testes disponíveis. Pacote `com.swordfish.lemuroid.debug`, versão `1.17.4-DEBUG`, código256, certificado anterior preservado. Não desinstalar nem limpar dados para atualizar. Não altera perfis, emulação, seleção de núcleos, ROMs ou saves.

## Verificações

| Verificação | Resultado | Evidência |
| --- | --- | --- |
| JVM app/compartilhado | 113 +38 =151 aprovados, zero falhas | `build/ui-polish-20261201/final-checks-arm64.log` e relatórios XML Gradle |
| Locadora Node | 26 verificações aprovadas: dois cenários de paginação,12 de fontes,6 de corridas de scan,6 de atalhos | Cinco scripts em `tools/validation/locadora-*`, incluindo `test_catalog_shortcuts.mjs` |
| Lint final | 0 erros,47 avisos | Mesmo log final e `lemuroid-app/build/reports/lint-results-freeDynamicDebug.txt` |
| Build ARM64 | Aprovado | `final-checks-arm64.log` |
| Build ARMv7 | Aprovado | `build/ui-polish-20261201/armv7-build.log` |
| Pacotes | ZIP íntegro, ABI isolada, mesmo conjunto de libs da1.17.3;17 arquivos Web idênticos e15 ícones com pixels idênticos por APK | `build/ui-polish-20261201/apk-verification.json` |
| Locadora visual | 1280×720,960×540,412×915; sem overflow horizontal móvel; H alterna e menu bloqueia alteração | Capturas `locadora-1280x720.png` e `locadora-mobile.png` no diretório de evidências |
| Arte | Cinco densidades, camadas adaptativas opacas e simulação de máscaras | `art-source/launcher-portal-20261201/android-mask-preview.png` |
| Atualizador real compilado | Seleciona ARM64/ARMv7; detecta versão superior a1.17.0/1/2/3 e suprime1.17.4 | `build/ui-polish-20261201/VerifyPublishedRelease.java` |

Na primeira rodada, mudanças de foco ainda eram finalizadas e o lint reportou posições de código inconsistentes. A árvore estabilizada foi recompilada e reanalisada integralmente, com sucesso no log final; não houve supressão nem relaxamento de regras.

## APKs

| Arquitetura | Bytes | SHA256 |
| --- | ---: | --- |
| ARM64 | 89.227.299 | `9235ef8deb6684bf792ed86e107b62dd01ef1eef07e3a39a5e2179cec33eb782` |
| ARMv7 | 83.594.334 | `03cee3a457e3c6a11078ae60acafba7ec8ed60f52cb49fa0172657601959f4d3` |

Certificado SHA256: `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`. Artefatos `VideoGame-v1.17.4-arm64-v8a.apk` e `VideoGame-v1.17.4-armeabi-v7a.apk` em `build/ui-polish-20261201`.

## Limites

Sem instalação/lançamento do APK, controle físico, áudio, gameplay ou sessão multiplayer entre aparelhos nesta etapa: celular e TV indisponíveis. O único ADB conectado era um Quest2, que não foi alterado. O teste de máscara é simulação, não captura do launcher Android. As verificações não comprovam conexão ininterrupta ou ausência de qualquer falha em todos os equipamentos.

Destino autorizado: [GitHub v1.17.4](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.4). Os APKs e hashes são conferidos antes de tornar a release pública/Latest. Evidências locais em `build/ui-polish-20261201`.
