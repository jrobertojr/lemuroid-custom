# Navegação TV limitada ao conteúdo — 10/12/2026

Pedido atual do usuário: direcional e analógico esquerdo devem selecionar apenas itens do catálogo em Jogar/Locadora. Filtros e ações externas devem ser acessados por botões do controle. Esta regra substitui a decisão anterior de permitir Cima abrir os filtros/Opções de Jogar.

## Diagnóstico e correções

- Locadora já respeitava o bloqueio introduzido em 1.17.20: cabeçalho/filtros sem foco espacial, console por L1/R1, baixados por SELECT, repositório por R3, busca por Y e menu por X. Foi verificada sem modificar seu código de produção.
- Jogar temático ainda enviava Cima na primeira linha aos filtros. Os seletores Sala de Consoles e Locadora Retrô também enviavam Cima a Opções. Esses caminhos foram removidos; filtros, Opções e ação no rodapé continuam clicáveis por toque, mas não recebem o cursor do controle. L1/R1, START/Menu, X/Y/SELECT e B conservam suas funções existentes.
- No Essencial nativo, os cabeçalhos laterais foram desabilitados e a linha de ações saiu do conteúdo navegável. START/Menu abre as ações, incluindo pastas, reescaneamento/cancelamento, sincronização quando disponível, configurações, favoritos completos e busca. A lista de jogos/consoles não precisa de cartões de configuração. SELECT reescaneia; L1/R1 troca a seção.
- O foco nativo é protegido por observação pública da árvore de Views, apenas em páginas de biblioteca visíveis do Essencial, com janela ativa. Um destino fora da grade retorna ao item anterior ou à grade. Busca, configurações e diálogos abertos pelo atalho conservam sua navegação interna. Pressões de atalhos exigem Down/Up com downTime correspondente e são descartadas ao perder foco/pausar. Nenhuma API restrita foi suprimida.

## Validação executada

- 182 testes JVM do aplicativo aprovados; lint sem erros, 46 avisos e uma informação.
- 30 testes Node direcionados: foco espacial, limites, restauração de origem, isolamento dos diálogos, D-pad, analógico esquerdo, drift/diagonal, repetição e exclusividade da ponte nativa, repositórios e menu TV.
- Builds FreeDynamicDebug ARM64 e ARMv7 aprovados. Mesmos pacote e assinatura; manteve-se a versão de trabalho já existente 1.17.21/código273, sem criar nova release pública nesta tarefa.
- Moto G54 atualizado por install -r, sem limpar dados. Instrumentação nativa verificou os oito temas personalizados e Essencial com teclas virtuais, limites e START/B; uma checagem adicional confirmou foco real da View dentro de BaseGridView após Cima e L1/R1.
- Locadora no WebView real/processo :locadora passou 12 critérios: layout, ponte nativa, menu por X, retorno por B, detalhes sem download, preservação do jogo de origem e permanência na grade após comandos repetidos nas bordas.
- Probes em tools/validation/tv-grid-lock. Evidências em build/tv-grid-lock-20261210. No teste do Essencial, a leitura do tema é substituída temporariamente só em memória; a preferência persistida é preservada e comparada ao fim. Não gravar manualmente o arquivo Harmony: ele tem journal.

Não houve controle físico ou TV real. Mapeamento do analógico foi validado nos testes de entrada; a instrumentação do aparelho usou teclas virtuais. Nenhuma ROM foi iniciada/baixada/excluída, nem saves, núcleos, perfis, molduras ou artes foram alterados. As mudanças anteriores de memória/Kaillera já existentes no projeto foram preservadas.
