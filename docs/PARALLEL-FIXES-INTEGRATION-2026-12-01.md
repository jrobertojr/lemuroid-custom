# Integração dos ajustes paralelos — 01/12/2026

Durante a inclusão das fontes PSP, apareceram mudanças locais de outro chat. O usuário confirmou que esse trabalho havia terminado. As mudanças foram preservadas e passaram por revisão independente antes da release conjunta1.17.5.

## Controles Arcade

Seleção de controle por jogo, sistema, núcleo e porta, com chave por URI; opções de controle ficam acessíveis mesmo quando são a única configuração do core. Índices antigos inválidos recebem fallback de apresentação válido. Preferência manual por jogo vence; escolha legada válida de controle não volante é conservada antes do automático. O volante legado global deixa de vazar para jogos não compatíveis.

A revisão encontrou que detectar gênero “corrida” não comprova o mapeamento dos pedais: Neo Drift Out, Thrash Rally e Over Top usam entradas digitais Neo Geo, enquanto o layout volante emite R2/L2. A seleção automática foi restringida ao core FBNeo e aos oito shortnames exatos de Super Hang-On verificados nos descritores; o detector de gênero continua separado. Out Run, Road Fighter, MAME, FBA e variantes não verificadas mantêm controle padrão/manual. Não prometer volante universal.

Fontes primárias: [driver FBNeo OutRun/Super Hang-On](https://github.com/libretro/FBNeo/blob/master/src/burn/drv/sega/d_outrun.cpp), [mapeamento Libretro FBNeo](https://github.com/libretro/FBNeo/blob/master/src/burner/libretro/retro_input.cpp), [entradas Neo Geo](https://github.com/libretro/FBNeo/blob/master/src/burn/drv/neogeo/d_neogeo.cpp). Dez testes JVM dos controles/detector cobrem preservação de preferências, isolamento por jogo e recusa da promoção incorreta.

## Multiplayer e identidade da ROM

O trabalho paralelo acrescentou sondagem de CRC da ROM local e dos candidatos ao download. A revisão corrigiu três riscos: CRC externo do ZIP não pode representar a ROM interna; sondagem parcial ou com candidatos desconhecidos não comprova divergência de todo o catálogo; uma leitura assíncrona não pode lançar um jogo depois de abandonar a seleção.

ZIP de console exige diretório central completo validado pelo EOCD, em sufixos limitados de4KiB/128KiB. ZIP64, diretório incompleto, contêineres sem identidade segura e sondas interrompidas permanecem desconhecidos. Não há fallback do CRC interno para o CRC do ZIP externo. A seleção usa EXACT_MATCH quando comprovado; MISMATCH somente quando todos os candidatos distintos foram conferidos e divergiram; restante permanece UNVERIFIED. Anúncio LAN não é rebatizado como CRC medido.

Antes de lançar, a intenção e o contexto são revalidados (servidor, aba, seleção, busca/filtro/ordem, sala e modais). Navegação relevante cancela a intenção. Os testes adicionados cobrem leitura limitada/CRC, múltiplos membros e diretório incompleto, candidatos parcialmente sondados e cancelamento. Não retoma sessão silenciosamente nem forja ABI, núcleo ou versão.

## Verificação e limites

Build integrado com167testes JVM aprovados e lint0erros/47avisos;28verificações Node da Locadora aprovadas. Sem controle físico, gameplay, instalação ou partida multiplayer entre aparelhos. A allowlist de controles é uma conclusão dos descritores e testes de política, não um benchmark real. Evidências de empacotamento/publicação em `docs/RELEASE-1.17.5.md`.
