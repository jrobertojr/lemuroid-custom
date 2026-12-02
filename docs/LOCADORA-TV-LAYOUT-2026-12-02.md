# Locadora TV — organização aprovada

O usuário aprovou a prévia de uma grade em toda a largura, com armazenamento permanente no topo, detalhes sob demanda e ações secundárias no Menu. Implementação preparada sobre a 1.17.9, sem alterar emulação, perfis, núcleos, molduras ou saves.

## Interface

- Cabeçalho único: identidade da Locadora e consulta real de armazenamento. Mantidos os volumes de dispositivo e destino quando diferentes, a indicação de capacidade desconhecida e a atualização em segundo plano já existente. Nenhuma capacidade foi inventada a partir do armazenamento interno.
- Catálogo em toda a largura, cinco colunas nos viewports de TV a partir de 1000 CSS px. Quatro ou três colunas nas larguras menores; altura compacta abaixo de 560 px. Em 1280×720 e 1920×1080, duas linhas completas de cinco cards foram medidas no navegador.
- Console e filtro compartilham uma linha. L1/R1 continuam trocando console; o trilho continua navegável com o direcional. SELECT/View/Share/− continua alternando a visibilidade sem deslocar o cursor; clique no filtro mantém os três estados.
- Cards com capa sem recorte e título, sem repetir região/tamanho/fonte em uma pilha de badges. Reconhecimento local mantém indicação de baixado e descrição acessível. Metadados completos continuam no diálogo existente.
- Resumo horizontal do jogo selecionado abaixo da grade, com console/região/tamanho/status e botão A para detalhes. O painel lateral permanente, seus temporizadores e suas consultas de arte a cada seleção foram retirados.
- Rodapé com Central, Buscar e Menu; confirmação fica no resumo/card. Biblioteca, Downloads e Configurações ficam no Menu. Atalhos L2/R2 anteriores continuam funcionando.
- Menu usa uma página do utility-modal já existente. Biblioteca/Downloads substituem essa página; B fecha diretamente para a origem no catálogo. Configurações fecha o modal, restaura a origem e abre a sidebar; B retorna ao catálogo. Não se empilham sidebar e utility-modal.
- A entrada em uma página diferente da Biblioteca começa na ação de detalhes do primeiro jogo, sem reaproveitar o vizinho espacial do antigo botão Menu. Uma escolha explícita de Fechar durante a consulta assíncrona é preservada.

## Android e preservação

As regras antigas de geometria/tipografia da TV injetadas por LocadoraWebActivity sobrepunham o CSS com `!important`. Foram removidas para que o APK use a mesma geometria validada no navegador. Paleta nativa, bridge, ownership dos eventos, ambos os analógicos, descarte de decoração fora da tela e estilos da sidebar foram preservados. Mobile não recebeu o novo layout de TV.

O portal do cabeçalho é uma cópia binária do launcher aprovado, proveniente de `art-source/launcher-portal-20261201`, sem nova geração de arte. Origem: `res/mipmap-xxxhdpi/lemuroid_launcher.png`; cópia Web em `assets/locadoura/assets/img/launcher-portal.png`.

Mantidos lotes de 24, janela de 240, scroll próprio da grade, identidades estáveis dos cards, prefetch pelas colunas reais e salvaguardas de downloads/SAF. Nenhuma alteração em fontes de ROM, transporte Multiplayer ou formatos de save.

## Evidências

- 65 verificações JavaScript: 59 existentes e seis novas de rotas do Menu, retorno, foco inicial e respostas assíncronas antigas.
- Navegador com catálogo empacotado e bridge/armazenamento/biblioteca simulados: cinco movimentos verticais percorreram índices 0→5→10→15→20→25, ampliando lote 24→48. Menu→Biblioteca→B preservou a identidade `Aerobiz Supersonic (U).zip` e scroll813. Menu→Configurações→B retornou ao card; H não alterou filtro na sidebar nem no diálogo. Downloads abriu pelo Menu. A abriu detalhes sem iniciar download.
- Em 1280×720, grid com cinco colunas de227px, linhas192px e dez cards inteiros; rodapé terminou em720. Em1920×1080, cinco colunas355px, linhas372px e dez cards inteiros; rodapé terminou em1080. Esses números são medidas de layout, não FPS.
- Mobile390×844: armazenamento terminou em48px e cabeçalho em104px; cards e navegação inferior mantidos. Capturas na pasta de evidências.
- A primeira rodada JVM detectou uma corrida no teste de chat preexistente: observar a mensagem no StateFlow não significa que o callback de aviso seguinte já ocorreu. O teste agora aguarda esse callback usando o mesmo awaitUntil e os mesmos limites, sem afrouxar os asserts e sem mudar o protocolo de produção.

Resultados finais de build, APKs, instrumentação Android e publicação: `docs/RELEASE-1.17.10.md` e `build/locadora-tv-layout-20261202`.

Limites: navegador e teclas virtuais não equivalem a controle físico. A TV de referência não foi utilizada nesta etapa; não foi iniciado jogo, download de ROM ou exclusão real. A aprovação visual não comprova desempenho em todos os equipamentos.
