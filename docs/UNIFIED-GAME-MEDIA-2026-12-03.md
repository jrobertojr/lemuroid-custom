# Identificação e mídia compartilhadas — 03/12/2026

Jogar (TV/celular) e Locadora agora compartilham GamePresentationRepository, GameMediaIdentity, GameMetadataEnricher e o mesmo ImageLoader Coil do aplicativo. A Locadora recebe imagens por endpoint interno controlado do WebView, sem tentar implementar outra sequência de fornecedores no JavaScript Android.

## Identidade e prioridade

O registro nativo exato tem prioridade, incluindo capa personalizada. Arquivos duplicados precisam da URI para escolher a capa personalizada; uma URI de outra edição/plataforma não autoriza reutilização. FBNeo e MAME2003Plus conservam IDs distintos na biblioteca. Títulos de ROMs ainda não baixadas consultam o mesmo provedor Libretro DB de Jogar, com sistema e nome do arquivo; não se inventa hash nem arquivo local. Tokens de uma letra são relevantes: Mega Man X não é Mega Man nem Mega Man 10. Continuações, artigos da série e filmes não são intercambiáveis.

Para imagens Libretro ausentes, o carregador tenta espelho do arquivo exato, índice do mesmo sistema/tipo, variantes limitadas de nome/região e, para capa, título/captura e enriquecimento opcional. Capturas não recebem uma foto da Wikipedia como se fosse gameplay. Hints HTTP de servidores LAN são admitidos; file/content arbitrários, recursão ao endpoint interno e URLs com credenciais/segredos são recusados. Capas content:// só vêm do registro nativo admitido.

Descrições usam o serviço comum de Wikipedia, português e depois inglês, validando tanto resultado de busca como resumo redirecionado. ScreenScraper e SteamGridDB respeitam as configurações existentes; Hasheous exige evidência explícita de correspondência para confirmar hash. Hash de ZIP/CHD/CSO não é identidade da ROM interna. A galeria aceita capa, captura, título, banner, logo e imagem de referência com rótulo próprio.

## Trabalho e memória limitados

Consultas de catálogo não fazem enriquecimento em massa: imagens continuam lazy e sinopses são solicitadas ao selecionar/abrir detalhes. Cache compartilhado tem limites, singleflight e expiração curta de falhas; falha transitória não fica permanente até reiniciar. Configuração dos fornecedores participa da identidade do cache sem expor segredos. HTTP de metadados tem limites de corpo e tempo, requisições canceláveis e concorrência limitada. Activity encerrada cancela seu trabalho; geração do modal impede resposta antiga de alterar o jogo atual ou o foco. Coil mantém os limites de memória/disco existentes.

## Limites

Nenhum fornecedor garante cobertura completa. A API ScreenScraper exige credenciais de desenvolvedor além da conta: o aplicativo não dispõe delas e não usa a identidade de outro scraper; uma conta isolada pode falhar e os demais caminhos continuam. SteamGridDB requer chave própria. Correspondência visual/nome não comprova versão, integridade ou compatibilidade da ROM.

Não houve download de ROM, alteração de saves ou preferências de emulação. Fontes/repositórios, R3/SELECT, paginação, modos, núcleos, molduras, artes aprovadas e rolagem completa da descrição foram preservados. O Moto G54 estava desconectado ao concluir; nenhum outro aparelho USB foi alterado. Sem validação física de TV, controle, imagem/áudio ou gameplay nesta etapa.

Resultados finais de testes e artefatos em docs/RELEASE-1.17.16.md e build/unified-media-20261203.
