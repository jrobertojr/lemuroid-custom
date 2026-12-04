# VideoGame 1.17.17 — Estabilidade da Locadora e saída de jogos

- **Locadora sem queda do app inteiro (`onRenderProcessGone`)**: se o processo renderer do WebView ficar sem memória, a `LocadoraWebActivity` recarrega a WebView de forma limpa (ou fecha apenas a Locadora em reincidência imediata) em vez de derrubar o processo principal e voltar para a tela de título.
- **Imagens `/__game_media/` muito mais leves**: compressão WebP (qualidade 82) em vez de PNG lossless 100%, tamanho ajustado (384 px capas / 640 px capturas), `Cache-Control` privado habilitado no lugar de `no-store`, `memoryCachePolicy(DISABLED)` no Coil para evitar duplicação em RAM e timeout de 12 s.
- **Respostas HTTP grandes sem pico no `evaluateJavascript`**: payloads acima de 48 KB do `httpRequest` passam a ser entregues por streaming local em `/__native_payload/<token>` (leitura única via `fetch()`), eliminando duplo escape de megabytes em string.
- **Saída de jogos mais segura**: `TERMINATION_GRACE_MS` em `BaseGameActivity` elevado de 50 ms para 600 ms para evitar que `exitProcess(0)` do processo `:game` ocorra antes de o Android concluir o retorno à tela principal.
- **Liberação preventiva de memória em segundo plano**: `onStop()` (TV e celular, em todos os perfis), `onTrimMemory()` e a abertura da Locadora em dispositivos com pouca RAM agora limpam caches em RAM do Coil, fallback de capas e malhas 3D — preservando 100% do visual, temas, rotação 3D/vinil, perfis, molduras, núcleos e saves.

## Validação e limites

Testes unitários JVM em `:lemuroid-app`, lint (`lintFreeDynamicDebug`, 0 erros) e builds `1.17.17-DEBUG` (código 269) para ARM64 (`arm64-v8a`) e ARMv7 (`armeabi-v7a`) aprovados.

Não houve teste físico na TV ou celular nesta etapa; a confirmação final de estabilidade prolongada na Locadora e na saída de jogos deve ser conferida nos aparelhos reais após atualizar.

APKs `1.17.17-DEBUG` / código `269` mantêm o pacote `com.swordfish.lemuroid.debug` e a assinatura debug anterior para atualização direta sem perda de dados.
