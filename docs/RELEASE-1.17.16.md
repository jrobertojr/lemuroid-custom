# VideoGame 1.17.16

- Jogar e Locadora agora usam a mesma lógica nativa para identificar jogos, carregar capas/imagens e buscar descrições.
- Capas personalizadas têm prioridade. A Locadora consulta o mesmo banco Libretro mesmo sem índice de imagens específico do console.
- Mais alternativas para imagens ausentes: espelho Libretro, variantes compatíveis e fontes opcionais configuradas. A galeria também recebe capa, captura e tela de título do enriquecimento.
- Descrições em português/inglês com validação do nome; proteção contra continuações diferentes e respostas atrasadas após trocar de jogo.
- Cache compartilhado limitado, falhas temporárias com nova tentativa, cancelamento ao fechar a tela e prazo total de imagem limitado. Falha de conexão na primeira fonte também permite tentar o espelho.
- Verificação de hash só confirma correspondência explícita; arquivos compactados/discos não são tratados como hash da ROM interna.

## Validação e limites

215 testes JVM e 98 verificações JavaScript aprovados; lint sem erros, com 46 avisos e uma informação. Builds ARM64 e ARMv7, pacote/código/assinatura, integridade dos APKs e conteúdo Web conferidos. Resultados detalhados e hashes acompanham os artefatos. Relatório técnico em docs/UNIFIED-GAME-MEDIA-2026-12-03.md.

A disponibilidade de cada capa/sinopse depende das fontes. SteamGridDB requer chave; ScreenScraper exige autorização de API além da conta. Não há garantia de cobertura completa.

O celular estava desconectado nesta etapa; não houve instalação nem teste físico em TV/controle. Nenhuma ROM foi baixada e nenhuma partida foi iniciada. Emulação, perfis, núcleos, molduras, saves, artes e fontes de download anteriores preservados.

APKs 1.17.16-DEBUG/código 268 mantêm pacote com.swordfish.lemuroid.debug e a assinatura anterior para atualização dos aparelhos ARM64/ARMv7. A release foi verificada com a lógica real do atualizador.
