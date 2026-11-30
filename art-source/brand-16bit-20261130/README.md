# Identidade pixel art 16 bits — 30/11/2026

Cinco originais gerados pela ferramenta nativa image_gen: emblema, splash e três capas da Central. A ferramenta não identifica uma versão específica DALL·E. Prompts completos estão nos arquivos *-prompt.txt; originais PNG preservados neste diretório, fora do APK.

Referências visuais pesquisadas online antes da geração: cenários de Sonic Mania (clusters, silhuetas, camadas de cenário) e busca de telas de jogos SNES. Referências consultadas, não incorporadas como assets:

- https://www.speedrun.com/sonic_mania
- https://www.pinterest.com/pin/316729786296645688/
- https://www.nintendo.co.jp/clvs/manuals/en_us/index.html (consulta complementar durante integração)
- https://en-americas-support.nintendo.com/app/answers/detail/a_id/27401/p/966 (consulta complementar durante integração)

As cenas finais são originais, sem reprodução de personagens/logos desses jogos. A inspiração 16 bits não afirma que os arquivos ou sua composição obedeçam todas as restrições de hardware SNES/Mega Drive.

Exportação reproduzível: `python tools/art/package_brand_16bit.py`, depois `python tools/art/prepare_brand_16bit_icons.py`. Capas/loading em 320×180, splash em 320×240, paleta de 64 cores. Emblema em 128×128/48 cores; resize nearest e sem dithering adicional no exportador. WebP lossless; cópias dos recursos de loading/emblema no shell Web da Locadora. As artes originais geradas têm dimensões maiores e são preservadas para edição futura.

`exports.json` contém dimensões, contagens de cores, tamanhos e SHA256 dos recursos. Ícones adaptativos, legados e banners TV são derivados do emblema/splash, sem redesenhar as artes por código. Loading reutiliza a cena de Jogar com composição escurecida e emblema sobreposto na interface. As artes dos nove temas e a geometria/texturas 3D aprovadas não foram alteradas.

## Revisão: splash em tela inteira

A versão inicial usava Fit e deixava faixas vazias. Substituído por Crop com seleção automática Android de arte vertical (216×480, 64 cores, drawable-port-nodpi) e horizontal (320×240). Sem esticar pixels. Original vertical gerado por edição nativa image_gen de splash-original.png; prompt em splash-portrait-prompt.txt. Referência online revisitada antes da edição: https://www.nintendo.com/en-gb/News/2017/October/Nintendo-Classic-Mini-SNES-developer-interview-Volume-5-Super-Mario-World-and-Super-Mario-World-2-Yoshi-s-Island-1290850.html . A identidade existente foi preservada, sem copiar sprites do jogo.
