# VideoGame 1.17.18 — Cache de capas em disco na pasta `cash` e descarga de imagens no scroll

- **Cache de capas em disco na pasta `cash` junto com as pastas dos jogos**: a Locadora agora grava e lê as capas em disco na subpasta `cash` dentro da pasta global de ROMs (pendrive/SAF, com `.nomedia`, ou `cacheDir/cash` como fallback quando não há pasta configurada), mantendo **zero bytes de imagem em RAM** no índice do app.
- **Limpeza automática das imagens mais antigas (LRU + espaço livre)**: ao atingir o limite de 64 MB / 600 arquivos ou quando o espaço livre do volume cai abaixo de 128 MB, as capas mais antigas da pasta `cash` são removidas automaticamente para dar lugar às novas conforme você navega.
- **Scanner ignora a pasta `cash`**: `StorageAccessFrameworkProvider` e `LocalStorageProvider` ignoram a pasta `cash` para que o scanner de ROMs nunca tente indexar capas em cache.
- **Zero decodificação de `Bitmap` no processo do app para capas HTTP**: `GamePresentationRepository.webImage()` transmite os bytes comprimidos diretamente (limite de 768 KB por imagem, máximo 2 downloads simultâneos) sem decodificar `Bitmap` no Coil nem baixar árvores inteiras do GitHub durante o scroll da grade.
- **Carregamento e descarregamento dinâmico no scroll do grid**: na Locadora (TV e celular), `IntersectionObserver` carrega as capas ao entrar na área visível (reaproveitando o cache da pasta `cash`) e remove o `src` dos cards que saem de vista para liberar memória de textura GPU/Skia do WebView.

## Validação e limites

Testes JVM em `:lemuroid-app` e `:retrograde-app-shared`, suítes JS (`test_tv_paging.mjs`, `test_mobile_paging.mjs`, `test_unified_game_media.mjs`), lint (`lintFreeDynamicDebug`, 0 erros) e builds `1.17.18-DEBUG` (código 270) para ARM64 (`arm64-v8a`) e ARMv7 (`armeabi-v7a`) aprovados.

Não houve teste físico na TV ou celular nesta etapa; validar no aparelho real após atualizar.

APKs `1.17.18-DEBUG` / código `270` mantêm o pacote `com.swordfish.lemuroid.debug` e a assinatura debug anterior para atualização sem perda de dados.
