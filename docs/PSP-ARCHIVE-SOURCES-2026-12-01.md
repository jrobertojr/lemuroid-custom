# Fontes PSP solicitadas — 01/12/2026

Adicionadas duas fontes internas, ativadas por padrão e com chaves independentes no menu Opções → Fontes:

- **Internet Archive PSP CSO**, `ia-psp-cso`: https://archive.org/download/psp-cso-collection
- **Internet Archive PSN Ghostware**, `ia-psp-psn`: https://archive.org/download/PSNCollectionByGhostware

Os conectores consultam somente `/metadata/{identifier}` ao carregar o catálogo, com cache nativo de uma hora e limite de2MiB por resposta. A coleta de01/12/2026 retornou286.559bytes/1.191arquivos na primeira fonte e409.746bytes/1.512arquivos na segunda. O parser de produção selecionou1.178CSO e1.507ISO, totalizando2.685entradas antes de qualquer fusão com as fontes anteriores. Esses números são uma fotografia do serviço remoto, não uma quantidade garantida no futuro nem jogos únicos sem versões.

Índice de imagens PSP em `data/art/psp.json`:1.247nomes de arquivo com alguma mídia e705com capa, a partir dos caminhos realmente presentes em https://github.com/libretro-thumbnails/Sony_-_PlayStation_Portable, commit `caa8a7f67f63ebaa470135edaa19366fd05731e8`. O gerador `tools/art/build_psp_art_index.py --metadata-dir build/psp-repositories-20261201` lê os dois JSON da API Archive e a árvore GitHub completa `libretro-psp-tree.json`. Faz correspondência de título normalizado completo, prefere região igual e usa outra região apenas como capa do mesmo título. Isso não identifica CRC, versão da ROM ou compatibilidade multiplayer. O índice tem157.450bytes; imagens continuam remotas no pipeline CDN/GitHub existente, sem copiar artes para o APK. Entradas sem correspondência conservam placeholder.

Arquivos privados, metadados, torrents, outros formatos e caminhos inválidos não viram cards. Os oito arquivos7z da primeira coleção ficam fora deste conector de CSO. URL por arquivo, nome, extensão, tamanho e região são preservados; caracteres especiais são codificados por segmento. Não preencher `archiveIdentifier` nesses objetos: o resolvedor desse campo é destinado ao ZIP de DOS e poderia substituir um CSO/ISO por outro arquivo.

PSP continua disponível com essas fontes mesmo se PSPDEV/PPSSPP Store e os demais catálogos forem desativados. Cada fonte pode ser desligada independentemente, sem remover arquivos baixados. Uma falha remota não impede o catálogo da outra fonte. Não houve alteração nos lotes de24cards ou na janela máxima de240.

O destino segue o pipeline existente: pasta específica configurada para PSP, pasta detectada ou subpastaPSP da raiz global; publicação `.part` e sincronização posteriores permanecem. CSO é aceito pelo core, mas o scanner atual não lê seu serial e pode depender de uma pasta identificável como PSP. Uma pasta personalizada com nome arbitrário não teve reconhecimento de biblioteca validado nesta etapa. ISO possui sondagem de cabeçalho; nenhuma extensão sozinha comprova compatibilidade de todos os conteúdos.

Validação: dois testes de integração novos no módulo real cobrem filtros, nomes aninhados/Unicode, tamanho inválido, destino direto sem resolvedor ZIP, desativação independente e falha isolada. Os14testes do catálogo passaram. O parser também foi executado contra os dois JSON obtidos da API real e confirmou os2.685alvos, sem baixar ROMs. A revisão visual encontrou e corrigiu a persistência do toggle de fontes no fallback Web: o catálogo relia o armazenamento enquanto o painel só alterava o cache em memória. O bridge nativo Android conserva seu fluxo anterior. Evidências em `build/psp-repositories-20261201`.

Sem download de jogo, instalação, gameplay ou teste físico em TV/celular. A disponibilidade e velocidade de transferência continuam dependendo do Internet Archive. As fontes não são rotuladas como homebrew ou licença aberta: o campo de licença indica “Conforme cada item”.

No navegador, as duas fontes isoladas renderizaram1.178/1.507entradas e juntas2.685, mantendo24cards iniciais. Duas sondas HTTP HEAD, uma por coleção, retornaram200 e Content-Length idêntico aos metadados; não transferiram o conteúdo dos jogos. Não representam teste de todos os links nem download completo.
