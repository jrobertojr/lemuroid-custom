# Navegação por controle — 1.17.8

## Objetivo e referências

Aplicar contratos de navegação de consoles ao launcher Android, preservando os temas e a emulação. Pesquisa e revisão independente: [relatório de referências](CONTROLLER-DASHBOARD-RESEARCH-2026-12-01.md).

As referências oficiais de Xbox, PlayStation, Steam e Android TV convergem em foco inequívoco, confirmação no alvo real, retorno previsível e acesso completo pelo direcional. Não foi realizada comparação presencial dos consoles nem declarada conformidade integral com suas diretrizes.

## Implementação

- Central: direções respeitam linhas e limites, sem saltos para a outra extremidade; seletor de temas adapta navegação à mesma quantidade de colunas visível; rolagem apenas quando necessário. Ações exigem Down/Up correspondentes, sem repetir confirmações por tecla mantida. B na raiz usa a confirmação de saída já existente.
- Jogar temático na TV: Cima na primeira linha ou nos carrosséis alcança os filtros; filtros são focáveis, com contorno distinto da seleção, e Baixo/B retorna aos jogos. A/Enter no cabeçalho age sobre o botão real. LB/RB continuam trocando filtros. Grades mantêm vizinhos por linha/coluna e limites; carrosséis lineares mantêm seu ciclo. Opções continua acessível no cabeçalho.
- Locadora: prioriza vizinho alinhado na direção escolhida, conserva o foco dentro do modal e restaura o documento/ação de origem após atualização do DOM. Histórico de escopos não é consumido por movimentação longa na lista. Foco DOM real é reconciliado com o motor espacial. Analógico usa eixo predominante; direcional tem prioridade sobre ruído do analógico.
- Busca TV recebe foco pelo mesmo motor espacial. Biblioteca conserva identidade por console, URI e ação; abre nos detalhes do primeiro jogo. Exclusão abre em Cancelar. Atualizações de downloads e Biblioteca preservam o foco quando o alvo continua disponível.

O conteúdo das ROMs, saves, núcleos, cinco perfis, molduras, artes, relógio GL e preferências não foram modificados. Não foi adicionada dependência de Xbox/Steam/PlayStation nem capturado botão de sistema Home/Guide.

## Verificação

- 59 verificações JavaScript: 51 testes Node (incluindo 16 de navegação), paginação TV, paginação mobile e seis verificações de atalhos.
- Navegador 1280×720 com interface real da Locadora e bridge/dados simulados: direita entre cards, abrir/fechar detalhes restaurando o jogo, busca focada, Biblioteca com 105 documentos de teste/24 por página, movimento vertical entre jogos e horizontal para Excluir, Cancelar inicial e Escape retornando à origem. Nenhum arquivo real foi excluído ou ROM baixada.
- Captura: `build/controller-polish-20261201/navigation-tv-demo.png`. Armazenamento e documentos nessa captura são dados demonstrativos.
- Android: resultados finais no relatório da release 1.17.8.

## Limites e integração

Não houve celular/TV disponível nem controle físico, gameplay, áudio audível ou medição de latência. O navegador não reproduz o FocusManager Compose nem comprova toda a navegação Android. Testar fisicamente D-pad, analógicos, A/B, LB/RB, botões mantidos, retorno entre telas e todos os temas continua necessário.

A implementação foi isolada em worktree da base 1.17.7. Alterações locais de outro chat em Multiplayer foram preservadas e não fazem parte desta candidata. A revisão encontrou riscos de abertura assíncrona tardia de chat e restauração concorrente de foco nesse trabalho; consultar o relatório de pesquisa. Esta release não declara esses riscos corrigidos nem estabilidade multiplayer sustentada.
