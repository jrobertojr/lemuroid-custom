# VideoGame 1.17.23

Código Android 275; pacote com.swordfish.lemuroid.debug; assinatura debug anterior preservada. Atualização sem limpeza de dados. Relatório técnico: [opções dos núcleos](CORE-GRAPHICS-OPTIONS-2026-12-10.md).

## Entrega

- Configurações gráficas/de desempenho e demais opções nativas dos núcleos na TV e no celular, com salvamento automático por núcleo/sistema.
- Valores manuais vencem os cinco perfis e passam a valer na próxima abertura. Os padrões existentes continuam os mesmos.
- Restaurar padrões com confirmação durante a partida ou pela biblioteca/X, para recuperar até uma configuração que impeça abrir o jogo.
- Catálogo antes da partida reutiliza a última descoberta real; sem descoberta anterior informa como obter a lista, mantendo o reset disponível.
- DuckStation legado expõe OpenGL e demais opções; negociação GLES3 corrigida. Software continua padrão dos perfis. Backend Vulkan/Direct3D não é oferecido pelo frontend GLES.
- Prefs nativas da TV conservam valor na anexação ao data store e não escrevem escolhas apenas por abrir o menu. Traduções incompletas não escondem valores novos do núcleo.

## Validação

238 testes JVM (52 compartilhados, 186 app), zero falhas/erros/skips. Lint: zero erros, 45 avisos e uma informação. Probe Android na Activity TV com 19 critérios de seleção, gravação, cancelamento, reset e hierarquia PreferenceDataStore, usando somente preferências em memória. Dois probes Duck ARM32/ARM64 carregaram/inicializaram/encerraram o core final com51 opções; quatro ELF e patches conferidos no manifesto.

APKs ARMv7/ARM64, fontes correspondentes dos núcleos modificados, resumo de validação e SHA256 são publicados na [release v1.17.23](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.23). O empacotador verifica ABI única, hashes dos quatro cores adicionais dentro de cada APK, pacote, versão e assinatura. O pacote ARMv7 é o adequado para a TCL de referência.

Não houve gameplay, BIOS/ROM carregada, áudio audível, benchmark de GPU, TV TCL nem controle físico nesta etapa. O mecanismo compartilhado foi validado; não se certificam todas as combinações gráficas de todos os jogos/núcleos. Saves, perfis, molduras, artes e escolhas anteriores foram preservados pela implementação.
