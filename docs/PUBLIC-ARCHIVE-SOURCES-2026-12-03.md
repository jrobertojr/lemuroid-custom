# Fontes públicas da Locadora — 03/12/2026

## Pesquisa e verificação

Pedido: preencher os oito sistemas sem fonte padrão e substituir PS1 Arquivista por CHDs públicos. Pesquisa pela API advancedsearch do Internet Archive, seguida de metadata e três HEADs anônimos por coleção (primeiro/meio/último arquivo elegível). Não houve autenticação, corpo de ROM baixado ou gameplay. Todos os27HEADs retornaram200, com Content-Length igual ao tamanho dos metadados. Nenhum arquivo elegível privado nem access-restricted-item nas nove coleções admitidas. Isso é evidência pontual de acesso, não integridade de ROM nem garantia de disponibilidade futura.

| Sistema | Arquivos | Coleção pública |
| --- | ---: | --- |
| Game Gear | 540 | [sega-game-gear-romset-ultra-us](https://archive.org/download/sega-game-gear-romset-ultra-us/) |
| Sega CD | 543 | [sega-mega-sega-cd-redump-collection](https://archive.org/download/sega-mega-sega-cd-redump-collection/) |
| Neo Geo Pocket | 9 | [CentralArquivista-NEOGEOPOCKET](https://archive.org/download/CentralArquivista-NEOGEOPOCKET/) |
| Neo Geo Pocket Color | 105 | [CentralArquivista-NEOGEO-POCKETCOLOR](https://archive.org/download/CentralArquivista-NEOGEO-POCKETCOLOR/) |
| WonderSwan | 125 | [CentralArquivista-BandaiWonderSwan](https://archive.org/download/CentralArquivista-BandaiWonderSwan/) |
| WonderSwan Color | 251 | [ef_bandai_wonderswan_color_no-intro_2024-04-08](https://archive.org/download/ef_bandai_wonderswan_color_no-intro_2024-04-08/) |
| FBNeo | 586 | [fbneo-parent](https://archive.org/download/fbneo-parent/) |
| MAME 2003-Plus | 5252 | [MAME_2003-Plus_Reference](https://archive.org/download/MAME_2003-Plus_Reference/) |
| PS1 CHD complementar | 639 | [psx_chd_torrent_2_20220105](https://archive.org/download/psx_chd_torrent_2_20220105/) |

Contagens são de arquivos, incluindo regiões, revisões, protótipos, programas e discos, não necessariamente jogos únicos. PS1 CHD Complementar usa psx_chd_torrent_2_20220105: coleção parcial com639CHDs; PS1 Rip CHD continua presente, sem promessa de coleção integral.

## Integração

PUBLIC_ARCHIVE_SOURCES centraliza ID, sistema, coleção, extensão e prefixo dos novos built-ins. Defaults Web/sidebar/Android e descoberta de sistemas foram atualizados. Coletor limita metadados2MiB/cache1h, rejeita caminhos inválidos, ignora arquivos privados e retorna vazio quando a coleção passa a ser restrita. Não usa archiveIdentifier; URL aponta ao arquivo escolhido. Arquivos de consoles diferentes não se misturam.

FBNeo somente fbneo_1_0_0_3_Parent/Parent games/ (586ZIPs), excluindo42samples. MAME2003Plus somente roms/ (5252ZIPs), excluindo artwork/samples/CHDs como entradas separadas. O uploader declara FBNeo1.0.0.3parent e MAME2003Plus non-merged de2025; não houve comparação binária com DAT dos núcleos nem execução. BIOS/CHDs/dependências de determinados jogos não são baixados automaticamente. Preservadas preferências manuais, núcleos e roteamento dos sistemas. Referência técnica: https://docs.libretro.com/guides/arcade-getting-started/ — ROMset precisa corresponder ao núcleo. Não usar catálogo MAME genérico como prova de compatibilidade.

PS1 Arquivista foi removida do catálogo de fontes e de sua allowlist de coleta; chave legada fica false nos defaults e não reativa a fonte caso true persistido. Nova fonte ia-ps1-chd-public toma seu lugar; PS1 Rip CHD mantida. PSP CSO/PSN e eXoDOS mantidos. Nenhuma ROM/configuração/salvamento foi apagada.

R3/teclaR/botão alternam fontes do console atual normalmente. Filtro de baixados, favoritos, foco, lotes24/janela240 e biblioteca permanecem nos pipelines existentes. Paginação de cards não é paginação HTTP universal dos metadados.

## Cobertura e limites

Comparação ALL_SYSTEMS com built-ins padrão e catálogo integrado:26/26 sistemas da Locadora possuem ao menos uma fonte configurada; antes faltavam8. Inclui os25sistemas nativos com aliases e MAME genérico. Não equivale a auditoria de acesso de todas as fontes anteriores, catálogo comercial completo ou compatibilidade de todos os jogos. Fonte própria de cada novo sistema está registrada em source-coverage.json.

Evidências em build/public-sources-20261203: search.json, candidates.json, metadata/, verified-sources.json, actual-metadata-check.json e source-coverage.json. Testes:86verificaçõesJS,196JVM, lint0erros46avisos1info. Ver docs/RELEASE-1.17.15.md.
