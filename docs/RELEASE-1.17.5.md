# VideoGame 1.17.5 — fontes PSP e integração de correções

Pacote `com.swordfish.lemuroid.debug`, versão `1.17.5-DEBUG`, código257. Assinatura anterior mantida; atualizar por cima, sem desinstalar nem limpar dados. Fontes PSP solicitadas nesta conversa e trabalho paralelo preservado após o usuário confirmar sua conclusão.

## Escopo

- Duas fontes PSP: CSO e PSN Ghostware, ativadas por padrão, com toggles independentes. Coleta atual:1.178CSO +1.507ISO. Filtros excluem metadados, privados e formatos fora desses conectores; sem resolvedor ZIP de DOS sobre arquivos PSP diretos.
- Índice Libretro PSP com1.247nomes contendo alguma mídia e705com capa; sem imagens ou ROMs copiadas para o APK. Persistência do toggle de fontes no fallback Web corrigida.
- Controle Arcade por jogo/núcleo/porta; legado válido preservado e automático volante limitado a core/ROM com mapeamento verificado.
- Verificação de identidade da ROM no multiplayer, CRC interno de ZIP separado do arquivo externo, incerteza explícita em sondas incompletas e guarda de intenção antes de lançar após leitura assíncrona.

Detalhes: [fontes PSP](PSP-ARCHIVE-SOURCES-2026-12-01.md), [revisão das correções paralelas](PARALLEL-FIXES-INTEGRATION-2026-12-01.md).

## Evidências

| Verificação | Resultado | Evidência local |
| --- | --- | --- |
| JVM integrado | 167 aprovados, zero falhas | `build/psp-repositories-20261201/checks-arm64.log`, XML Gradle |
| Locadora Node | 28 verificações aprovadas | Cinco scripts em `tools/validation/locadora-*` |
| Lint | 0 erros,47 avisos | Mesmo log integrado e relatório lint do app |
| Parser + API real | 2.685alvos diretos, nomes e tamanhos preservados | `catalog-verification.json` no diretório de evidências |
| HTTP dos alvos | Duas requisições HEAD, uma por fonte,200 e tamanhos corretos; sem corpo dos jogos | `link-headers.json` |
| Navegador | 24cards iniciais;1.178/1.507/2.685com fontes isoladas/juntas; capas disponíveis carregaram pelo fallback GitHub | `psp-catalog.png` |
| Build ARM64 | Aprovado; reempacotado após o índice PSP | `final-arm64-build.log` |
| Build ARMv7 | Aprovado | `armv7-build.log` |
| Pacotes | ZIP íntegro, ABI isolada, conjunto de libs preservado;18arquivos Web/índice PSP idênticos e15ícones com pixels idênticos por APK | `apk-verification.json` |
| Atualizador compilado | ARM64/ARMv7 corretos, nova versão detectada sobre1.17.0–1.17.4, mesma versão suprimida | `VerifyPublishedRelease.java` |

| APK | Bytes | SHA256 |
| --- | ---: | --- |
| ARM64 | 89.357.856 | `e151ffc2055cb1e8035ea199cbf7a403fdef5e7858a044b142b117f354ab578d` |
| ARMv7 | 83.659.280 | `e90736810badc39d9210a288a1ac93014a7d4f9a1399781702c514ee888dc709` |

Certificado SHA256 preservado: `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`.

Sem instalação, gameplay, controle físico, áudio ou sessão multiplayer entre aparelhos. Não houve download de ROM. Os resultados não garantem disponibilidade futura do serviço, cobertura de capas completa ou conexão ininterrupta. Perfis de emulação, núcleos, molduras, splash, temas, ícone aprovado e saves preservados.

Destino autorizado: [GitHub v1.17.5](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.5). Artefatos locais em `build/psp-repositories-20261201`. Conferência de assinatura, arquitetura, arquivos e hashes precede publicação Latest; o atualizador compilado é validado com os nomes retornados pela API pública.
