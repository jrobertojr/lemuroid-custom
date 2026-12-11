# Pesquisa de fontes de mídia — 10/12/2026

## Conclusão

Jogar e Locadora já compartilham GamePresentationRepository, GameMetadataEnricher e Coil, conforme `UNIFIED-GAME-MEDIA-2026-12-03.md`. Mais fornecedores não resolvem uma resposta tardia que substitui a imagem válida por conteúdo vazio ou por uma URL ainda não carregada. Preservar a última imagem válida, identidade da seleção, caches e matching é prioridade.

A pesquisa não incluiu instalação, alteração de preferências, jogos, downloads de ROMs ou comunicação com responsáveis pelos serviços. Foram consultados documentos oficiais, metadados públicos e bancos em memória. Os snapshots gerados em `build/media-research-20261210` contêm nomes de arquivos e proveniência, não imagens.

## Comparação

| Fonte | Acesso e cobertura | Aplicação recomendada |
| --- | --- | --- |
| [Libretro thumbnails](https://github.com/libretro-thumbnails/libretro-thumbnails) e [database](https://github.com/libretro/libretro-database) | Públicos, por sistema/nome; capas, capturas e títulos. Incluem DOS e Arcade. | Ampliar índices compactos locais de nomes reais. Espelho melhora disponibilidade, mas não representa um banco independente. |
| [ArcadeItalia](https://adb.arcadeitalia.net/service_scraper.php) | API pública por nome exato do romset; história, flyer, captura, título, marquee. | Complemento especializado de Arcade. Exibir atribuição e copyright da história. Recomenda uma conexão por IP e solicita aviso ao responsável antes do uso. Não houve envio de mensagem. |
| [GameTDB](https://www.gametdb.com/DS/Downloads) | Download público de bancos/artes, sem conta, IDs de jogo e região. DS e 3DS entre os sistemas do aplicativo. | Boa adição futura com vínculo exato arquivo/serial/plataforma/região → ID. Não inferir ID de capa apenas pelo título. |
| [OpenVGDB](https://github.com/OpenVGDB/OpenVGDB/releases) | Banco SQLite público, hashes/serial/arquivo/título/região, descrições e URLs de capas; 43 sistemas, incluindo PSP/PS1/N64/Arcade, sem DOS. | Candidato a índice offline. Última release consultada é de 2021 e a permissão de redistribuição não está esclarecida no README; não empacotado nesta pesquisa. |
| [LaunchBox](https://launchbox.featurebase.app/en/help/articles/8890692-getting-started-with-the-launchbox-games-database) | Banco amplo com títulos alternativos, descrição e artes. Exportação pública grande. | Candidato a índice gerado fora do aparelho; não baixar banco inteiro na abertura da TV. A consulta pública não esclarece por si só a redistribuição de um banco derivado. |
| [ScreenScraper](https://www.screenscraper.fr/webapi2.php) | Conta e identidade de desenvolvedor; busca por hash/nome/sistema, mídias e descrições. | Já opcional. Conta do usuário sem credenciais de desenvolvedor não garante funcionamento. Não utilizar identidade de outro scraper. |
| [TheGamesDB](https://api.thegamesdb.net/) | API com chave própria, plataformas, imagens, descrições e consulta por hash. [Chave exige login](https://api.thegamesdb.net/key.php). | Complemento geral viável com credenciais legítimas e tratamento de quota. Não presumir API anônima. |
| [IGDB](https://api-docs.igdb.com/) | Aplicação Twitch, Client ID/secret e OAuth; plataformas, aliases, descrições, capas e screenshots. | Backend para proteger segredo; maior custo operacional que um índice local. |
| [RAWG](https://rawg.io/apidocs) | Chave obrigatória; plano gratuito anunciado com 20 mil solicitações/mês, atribuição e uso não comercial. | Não identifica ROM por hash. Se adotado, esclarecer diferenças entre seção de preços e termos comerciais apresentados na mesma página. |
| [SteamGridDB](https://www.steamgriddb.com/api/v2) | Chave própria, artes como posters/heroes/logos. | Já opcional; não substitui descrição ou identificação de edição/plataforma. |
| [Internet Archive](https://archive.org/developers/md-read.html) | JSON público por item, arquivos e campos do item. | Aproveitar quando o item corresponde ao jogo; capa/descrição de uma coleção não serve para cada ROM nela. |
| [Wikidata](https://www.wikidata.org/wiki/Wikidata:Data_access) e [Commons](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia) | Wikidata CC0, com plataformas, IDs, idiomas e links; arquivos Commons têm condições individuais de atribuição/licença. | Wikidata ajuda a resolver identidade e encontrar a Wikipedia correta. Sua descrição curta não é uma sinopse. P18 é imagem representativa, não garantia de capa/gameplay. |

## Sondagens reproduzíveis realizadas

- ArcadeItalia `service_scraper.php?ajax=query_mame&game_name=mslug&lang=en`: HTTP 200, JSON release 6, nome exato `mslug`, história e URLs de captura/título/marquee/gabinete/flyer. A resposta estava comprimida em gzip. A documentação atual indica uma ROM por consulta; não implementar o antigo comportamento de lotes como requisito.
- OpenVGDB release oficial `v29.0`: publicada em 11/11/2021, ZIP 9.118.645 bytes, SQLite 42.288.128 bytes. Banco aberto em memória para conferir tabelas ROMs/RELEASES/SYSTEMS e cobertura; não instalado no aplicativo.
- LaunchBox `https://gamesdb.launchbox-app.com/Metadata.zip`: HEAD anônimo HTTP 200, 111.506.842 bytes no momento da consulta. Não foi baixado o banco completo.
- GameTDB `dstdb.zip?LANG=EN`: ZIP 1.515.542 bytes, XML 9.638.406 bytes, 8.460 registros. `3dstdb.zip?LANG=EN`: ZIP 1.164.715 bytes, XML 7.843.134 bytes, 4.785 registros. Contagens são registros, não jogos únicos nem cobertura comprovada de capas.
- GameTDB páginas oficiais DS/AMCE e 3DS/AMKE associaram Mario Kart DS USA e Mario Kart 7 USA, respectivamente. URLs reais de capa publicadas: `https://art.gametdb.com/ds/cover/US/AMCE.jpg` e `https://art.gametdb.com/3ds/cover/US/AMKE.jpg`. Não foi baixada a imagem nesta pesquisa.

A [FAQ GameTDB](https://www.gametdb.com/Main/FAQ) autoriza uso da base/arte em software com link ao serviço e solicita contato sobre o projeto. Uso do banco em website exige permissão explícita segundo a mesma FAQ. Não é uma API que exige chave. O aplicativo atual não expõe serial em Game nem no contrato de GamePresentationRepository; o scanner 3DS lê produto CTR, mas isso não constitui vínculo persistente disponível ao enriquecimento. Uma integração precisa transportar a identidade verificada ou gerar um índice de arquivo/plataforma/região para ID. Há campos localizados vazios ou inconsistentes; validar o título antes de aplicar sinopses.

## Índices Libretro coletados

Onze snapshots oficiais de Named_Boxarts, todos com `truncated: false`, SHA da árvore, SHA da raiz, URL, instante UTC e SHA256 do JSON em arquivos `.provenance.json`:

| Sistema | Nomes PNG |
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
| PC Engine/TurboGrafx-16 | 479 |

Total de 17.778 nomes; variantes e regiões contam separadamente. Não representa 17.778 jogos adicionais, tampouco imagens já baixadas. O agente de implementação converteu os snapshots em índices gzip determinísticos, com manifest de proveniência.

Os índices evitam depender de consultas GitHub Trees durante a navegação. A [API GitHub limita acesso REST anônimo a 60 solicitações por hora/IP](https://docs.github.com/en/rest/using-the-rest-api/rate-limits-for-the-rest-api). Índice local não impede indisponibilidade do servidor de imagens, mas reduz essa fonte de falhas na descoberta.

## Critérios de confiabilidade

Manter sistema e edição na identidade; preservar números/romanos significativos e rejeitar ambiguidades. Não tratar hash de ZIP/CHD/CSO como hash da ROM interna. Uma resposta vazia, timeout ou troca de fornecedor não deve apagar imagem já exibida. URLs candidatas só substituem a imagem atual depois de carregadas. Cache negativo transitório curto, sucesso persistente limitado, cancelamento e limite de concorrência devem ser compartilhados pelas duas telas. Captura, título, flyer, capa e imagem de referência precisam conservar seus tipos.

Wikidata pode conectar títulos alternativos/idiomas por entidade, verificar plataforma P400 e fornecer fatos; usar somente entidade confirmada, sem aceitar o primeiro resultado textual. Commons e P18 não devem alimentar automaticamente o campo capa: foto de gabinete, cartucho ou evento pertence à galeria de referência. Nenhuma fonte garante cobertura completa nem acesso contínuo.
