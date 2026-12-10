# Capas, galeria e metadados compartilhados — 10/12/2026

## Diagnóstico e correções implementadas

Jogar TV/mobile e Locadora Android compartilham GamePresentationRepository e os fornecedores de metadados. Entretanto, o caminho de imagem do WebView havia passado a fazer HTTP bruto, deixando de executar CoverFallbackInterceptor. Isso eliminava justamente a busca por índice do mesmo sistema, variantes de nome/região e enriquecimento já usados por Jogar. O cliente Web agora usa o mesmo interceptor e transmite sistema, arquivo, tipo e escopo. Grid só reutiliza enriquecimento em cache, sem disparar scraping por milhares de cards; detalhes podem enriquecer sob demanda. A compactação e o cache de bytes existentes permanecem.

Na galeria da Locadora havia dois mecanismos capazes de produzir a imagem que aparece e desaparece:

- A resposta de metadados substituía uma URL já visível por outro endpoint equivalente, sem comprovar que a nova resposta carregaria. Agora conserva a URL existente e registra a alternativa como fallback.
- Thumbnails recriados mantinham callbacks antigos que removiam itens por índice numérico. Uma resposta atrasada podia excluir outro item ou outra abertura do modal. Agora o callback exige que o elemento ainda pertença à galeria e que o objeto da foto ainda seja o atual. O estágio principal também trata suas próprias falhas, pois a requisição grande pode falhar mesmo quando a miniatura carregou. Cada requisição ganha um elemento de imagem próprio, associado à identidade da foto, URL e geração do modal; eventos de elementos anteriores são ignorados. O estágio tenta alternativa disponível ou uma única repetição da URL e depois mostra indisponibilidade explícita sem excluir a foto. Não depende de miniaturas lazy fora da tela. Metadados posteriores podem recuperar a imagem com uma nova alternativa.

Uma foto já comprovadamente carregada não é eliminada por falha transitória de um thumbnail duplicado. Remover foto anterior à selecionada conserva a seleção. Atualização de thumbnails conserva o foco na mesma foto quando ele já estava nessa galeria, sem puxar foco de outros controles. Atualizar o estágio com a mesma URL não reinicia a requisição.

O HTTP Web agora é cancelável de verdade pelo cancelamento da coroutine, incluindo fechamento/timeout. O orçamento de 12 segundos começa somente após a vaga do limitador, para que espera na fila não vire um falso “sem imagem”. Falhas transitórias são tentáveis novamente após 30 segundos, em vez de ficarem cinco minutos no cache negativo. O cancelamento do enriquecimento pelo interceptor é traduzido na fronteira HTTP já existente, sem escapar como CancellationException no trabalhador do OkHttp.

## Índices locais de cobertura

Foram empacotados 11 snapshots completos, com 17.778 nomes de capas e 154.822 bytes comprimidos. Não foram distribuídas novas imagens: o APK contém apenas nomes de arquivos. Fontes: organização oficial https://github.com/libretro-thumbnails; árvores exatas, data UTC, SHA256 da entrada e gzip, contagem e URL estão em `lemuroid-app/src/main/assets/game-media-index/manifest.json`.

| Sistema | Nomes de capas |
| --- | ---: |
| PlayStation | 9.537 |
| DOS | 4.659 |
| Game Gear | 1.056 |
| Sega CD | 609 |
| Neo Geo Pocket | 11 |
| Neo Geo Pocket Color | 118 |
| WonderSwan | 299 |
| WonderSwan Color | 239 |
| Atari Lynx | 434 |
| Atari 7800 | 337 |
| PC Engine / TurboGrafx-16 | 479 |

O índice local é consultado antes de GitHub Trees. Isso reduz a dependência da quota anônima de API durante o uso desses sistemas. Preserva o limite de um índice em memória nos aparelhos restritos e dois nos demais. Os arquivos usam extensão `.idx` com conteúdo gzip: a extensão `.gz` faz AAPT descompactar/renomear assets automaticamente, quebrando o caminho e o GZIPInputStream em execução. Tipos sem snapshot continuam com a política anterior. Imagens continuam remotas e lazy; o snapshot não torna uma capa inexistente disponível nem garante correspondência com qualquer hack/tradução. O validador rejeita árvores truncadas, paths, snapshot/hash divergentes e índices excessivos. O matcher anterior preserva distinção entre sistemas e sequências.

Gerador reproduzível, usando snapshots auditados e seus arquivos `.provenance.json`:

```text
python tools/art/build_game_media_indexes.py --metadata-dir build/media-research-20261210
```

A pesquisa de novos bancos e os limites de autenticação, volume e identificação estão em `docs/GAME-MEDIA-SOURCES-RESEARCH-2026-12-10.md`. Nenhuma integração fictícia com API sem chave foi adicionada. ScreenScraper, SteamGridDB e Wikipedia mantêm suas preferências e validação compartilhadas; descrições não recebem conteúdo de jogos diferentes para aparentar mais cobertura.

## Evidências e limites

Executado nesta tarefa:

- `test_unified_game_media.mjs`: 16 testes aprovados, incluindo callback atrasado, URL válida preservada, modal reaberto, isolamento por sistema/arquivo/URI, timeout, cancelamento, falha do estágio com miniatura válida e falha sem miniatura carregada.
- `test_bundled_art_indexes.mjs`: dois testes aprovados, conferindo todos os arquivos gzip, hashes, quantidades, limites e os 11 sistemas.
- Regressão conjunta com `test_tv_grid_lock_and_modal.mjs`, `test_menu_routes.mjs` e `test_catalog_shortcuts.mjs`: 33 subtests Node aprovados (o script de atalhos contém oito critérios próprios). Nenhuma exclusão/download real de ROM.
- `git diff --check`: sem problemas nos arquivos alterados.

Adicionado `BundledArtworkIndexTest.kt`: três testes JVM para leitura limitada, nomes com acentos, paths e distinção de sequências. Execução JVM/build/lint integra-se à validação conjunta da release pelo agente principal; não foi executada separadamente neste subtrabalho.

O usuário proibiu instalação nesta etapa. Nenhum APK instalado, aparelho USB alterado, preferência/saves/core/perfil/moldura/arte modificados. Sem validação visual atual na TV, controle físico, gameplay ou garantia de catálogo infalível. Uma capa ausente no fornecedor, nome ambíguo ou rede indisponível ainda pode resultar em indisponibilidade explícita.
