# Portal pixel — ícone Android

Arte original criada por `image_gen` em 01/12/2026, em resposta ao pedido de usar Dall-E, sem versão de modelo informada pela ferramenta. Não reutiliza marcas de outros launchers. As variantes anteriores de controle foram descartadas.

## Referências pesquisadas

- https://pegasus-frontend.org/ — silhueta simbólica reconhecível de um launcher.
- https://playnite.org/ — identidade de biblioteca de jogos, em vez de representar apenas um console.
- https://bonpleincapital.itch.io/pixel-art-item-icon-generator — legibilidade de gemas e itens em grades pequenas; referência conceitual, sem copiar assets.
- https://source.android.com/docs/core/display/adaptive-icons — camadas 108dp, máscaras e área segura.

## Prompt

Design ONE beautiful distinctive professional Android launcher app icon for a premium retro game library. Original concept: a luminous faceted pixel-art portal gem, a chunky hexagonal jewel with an unmistakable dark play-triangle cutout at its center, suggesting opening a portal to many classic game worlds. Not a controller, not a console, not a mascot, not a letter, no text. Use striking jewel turquoise and electric mint on top and left facets, royal violet and deep purple on right and lower facets, one tiny ivory pixel glint integrated into upper facet. Beautiful carefully composed SNES/Mega Drive era 16-bit pixel craftsmanship, consistent coarse 64x64 pixel grid, crisp stair-stepped edges, about 9 flat colors, no smooth antialiasing, no blur, no realistic rendering. Symmetrical strong jewel silhouette, immediately legible at 48px. Background fills EVERY pixel of square edge-to-edge with deep ink navy. Jewel is very large, approximately 78 percent of width and height, centered, ample vivid facets around triangular negative space. Android launcher ready: fully opaque square artwork, absolutely no transparency, no built-in round corners, no inset rounded square, no external frame, no surrounding presentation canvas, no icon within another icon. Under a round mask the tips can approach mask edges but central play symbol must be fully safe. Modern minimal brand mark with memorable pixel silhouette and premium color contrast. Inspiration principles only: the bold symbolic silhouettes of Pegasus and Playnite launcher branding and the readable colorful pixel gems of classic 16-bit adventure inventory icons. Do not copy any existing logo. Full-bleed opaque app tile, one finished icon only.

## Empacotamento

`python tools/art/package_portal_launcher.py`: amostragem nearest, grade 64², paleta de até 24 cores, cinco densidades; camada adaptativa opaca 108dp com arte em 78dp e fundo contínuo. O viewport estático central de 72dp preserva o símbolo nas máscaras redonda e quadrada arredondada. A prévia é uma simulação de máscara, não captura de launcher físico. Não altera splash, banners TV ou temas. Originais e prévias ficam fora do APK.
