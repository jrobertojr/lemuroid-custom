# VideoGame 1.17.3 — evidências de release

## Escopo

Release autorizada pelo usuário, com correções de multiplayer, cinco perfis de emulação, carregamento progressivo/filtro da Locadora e as alterações anteriores de aviso de atualização e saída/salvamento dos jogos. Projeto Android/Kotlin existente; Gradle8.10.2, AGP8.7.1, Kotlin2.0.21 e JDK17. Não foram adicionadas novas bibliotecas de transporte, núcleos ou artes nesta etapa; licenças e atribuições anteriores foram preservadas.

Pacote **com.swordfish.lemuroid.debug**, versão **1.17.3-DEBUG**, código **255**, mantendo a identidade instalada anteriormente. A versão pública é v1.17.3, superior também aos builds locais1.17.2. A assinatura debug existente foi mantida; não foi trocada para o certificado de outro buildType. Atualizar por cima, sem desinstalar ou limpar dados.

## Checks

| Verificação | Ambiente/comando | Resultado | Evidência |
| --- | --- | --- | --- |
| JVM do app | `:lemuroid-app:testFreeDynamicDebugUnitTest` | 113 aprovados | `lemuroid-app/build/test-results` |
| JVM compartilhados | `:retrograde-app-shared:testDebugUnitTest` | 38 aprovados | `retrograde-app-shared/build/test-results` |
| Locadora | Quatro arquivos `node --test`, indicados no relatório da paginação | 20 aprovados | `build/multiplayer-audit-20261130/node-tests.txt` |
| Lint | `:lemuroid-app:lintFreeDynamicDebug` | 0 erros,47 avisos e1 informação | `build/multiplayer-audit-20261130/final-checks.log` |
| Builds ARM64/ARMv7 | `:lemuroid-app:assembleFreeDynamicDebug`, com parâmetros de ABI específicos | Ambos aprovados | `build/multiplayer-audit-20261130/*-build.log` |
| ZIP/ABI/versão/pacote/assinatura | Python zipfile, aapt e apksigner35 | Ambos aprovados | `build/multiplayer-audit-20261130/apk-verification.json` |
| Assets Web finais | Comparação byte a byte dos16 JS/CSS com cada APK | Idênticos | Mesmo JSON |
| Seleção/versão do atualizador | Harness Java usando as classes Kotlin compiladas do app | ARMv7/ARM64 corretos; atualização a partir de1.17.0/1/2; mesma versão não oferece atualização | `build/multiplayer-audit-20261130/VerifyPublishedRelease.java` |
| Instalação/lançamento do APK e gameplay entre aparelhos | Celular/TV não disponíveis | **Não executado** | Limitação explícita |

## APKs

| Arquitetura | Bytes | SHA256 |
| --- | ---: | --- |
| ARM64 | 89.355.073 | `0304e565a06c447357205a798a3c18117e3f647706bab12f4923ada751ee2528` |
| ARMv7 | 83.722.116 | `c4bfba726792fabc6582beace86c2c34ca5957eff6a1e6554ea563d6e9a65d99` |

Certificado SHA256: `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`.

Artefatos em `build/multiplayer-audit-20261130/VideoGame-v1.17.3-arm64-v8a.apk` e `VideoGame-v1.17.3-armeabi-v7a.apk`. Destino autorizado: [release GitHub v1.17.3](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.3), publicada com os dois APKs e hashes; sem anúncio prévio como Latest antes de ambos estarem disponíveis.

Na Central, a opção de versão/Verificar no GitHub ou o aviso de atualização conduz ao download e instalador. O layout aceita toque ou navegação por controle, como já implementado; o controle físico não foi testado nesta etapa. Validação da API pública após publicação fica registrada no diretório de evidências, sem representar instalação nos aparelhos.

## Limites

Não houve teste de áudio, partidas reais, estabilidade prolongada da rede ou instalação nos dispositivos nesta etapa. Não há garantia de conexão ininterrupta, de60FPS ou de compatibilidade com todos os anfitriões/ROMs/núcleos. A aplicação permanece dependente dos serviços públicos existentes. Não foram incluídas ROMs do usuário nos artefatos novos.

Detalhes: [multiplayer](MULTIPLAYER-STABILITY-2026-11-30.md), [perfis](FIVE-PERFORMANCE-PROFILES-2026-11-30.md) e [Locadora](LOCADORA-PAGINATION-2026-11-30.md).
