# VideoGame 1.17.19 — Locadora isolada em processo próprio (`:locadora`) e proteção de memória para TV 32 bits

- **Locadora isolada em processo dedicado (`:locadora`)**: a `LocadoraWebActivity` agora executa em processo próprio (`android:process=":locadora"`), separando o motor WebView/Chromium do processo principal (`MainTVActivity` / `MainActivity`). Ao sair da Locadora, o processo `:locadora` é encerrado para devolver imediatamente ~200 MB de memória nativa à TV/celular.
- **Proteção específica para TV 32 bits (`armeabi-v7a`, ~2 GB RAM)**:
  - `android:largeHeap="true"` no manifesto e `WebView.RENDERER_PRIORITY_BOUND` no renderizador.
  - Capas da grade compactadas em WebP até **240 px** em dispositivos 32 bits (320 px em 64 bits) e imagens de detalhe até **560 px** (720 px em 64 bits), armazenadas na pasta `cash/` junto às ROMs com limpeza periódica automática (3 dias / 48 MB / 400 arquivos / 128 MB livres).
  - `WebSettings.LOAD_NO_CACHE` na TV / 32 bits e `Cache-Control: no-store` nas capas servidas via `/__game_media/` para evitar duplicação em memória/cache interno do Chromium.
  - Descarga imediata de texturas GPU/Skia de capas fora da tela (substituição por GIF 1×1 transparente antes de remover `src`) e resposta ativa a `onTrimMemory` / `onLowMemory`.
- **Sincronização de biblioteca entre processos**: `LocadoraLibrarySyncReceiver` agenda o rescan do WorkManager no processo principal após downloads, exclusões ou sincronização manual na Locadora.
- Inclui também todas as melhorias da `1.17.17` e `1.17.18` (cache em disco `cash/`, scanner ignorando `cash/`, transição de saída de jogos e recuperação de renderizador).

## Validação e limites

- Testes JS (`test_tv_paging.mjs`, `test_mobile_paging.mjs`) e builds `1.17.19-DEBUG` (código `271`) para `armeabi-v7a` e `arm64-v8a` aprovados.
- Medição real no Moto G54 5G (`arm64-v8a`) com a Locadora aberta: processo principal caiu de 582 MB para 229 MB RSS e renderizador WebView de 333 MB para 128 MB RSS, sem crashes.
- A TV TCL 32 bits não estava conectada na rede nesta etapa; validar diretamente na TV após atualizar pelo atualizador do app.
- APKs `1.17.19-DEBUG` / código `271` mantêm o pacote `com.swordfish.lemuroid.debug` e a assinatura debug anterior para atualização sem perda de dados.
