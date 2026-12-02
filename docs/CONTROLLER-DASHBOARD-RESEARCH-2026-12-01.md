# Navegação por controle: referências e revisão independente

Data: 01/12/2026. Revisão somente leitura de produção. Base: worktree `C:/Temp/lemuroid-controller-polish-20261201`, HEAD da release 1.17.7; o WIP de Multiplayer foi consultado separadamente no diretório principal. As linhas abaixo são as observadas nesta revisão e podem mudar durante a implementação dos outros agentes.

## Referências oficiais

| Referência | Princípio documentado | Aplicação proposta ao app |
| --- | --- | --- |
| [Xbox XAG 112 — UI navigation](https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/112) | Navegação consistente, ordem coerente com a organização visual, retorno previsível e instruções persistentes. Loop é indicado para estruturas lineares; não é obrigação para grades multidirecionais. | Manter A confirmar/B voltar e apresentar ações contextuais sempre na mesma região; escolher conscientemente limites e retorno das grades. |
| [Xbox XAG 113 — UI focus handling](https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/113) | O jogador deve reconhecer o elemento focado; a ativação deve agir sobre esse elemento. | Evitar seleção virtual e foco nativo apontando para ações diferentes; contorno visível precisa corresponder ao destino de A. |
| [PS5 — funções dos botões](https://www.playstation.com/en-us/support/hardware/ps5-button-functions/) | Direcional realça itens; Cross seleciona o realçado, Circle cancela, Options abre opções e Square oferece comandos contextuais. PS distingue central rápida e tela inicial. | Uma ação principal previsível e opções contextuais explicitamente rotuladas. Usar MENU/START conforme o contrato Android do app; não capturar o botão de sistema PS/Home. |
| [Steamworks — preparação para Deck/Machine](https://partner.steamgames.com/doc/steamhardware/recommendations?language=english) | Configuração padrão deve permitir acesso à funcionalidade pelo controle; entrada de texto deve ter teclado na tela. Conteúdo individual deve permanecer acessível offline. | Validar também estados vazios, erro, busca, senha e IP somente com controle. Biblioteca local não deve depender de catálogo remoto. APIs Steam não são propostas como dependência Android. |
| [Android Compose — solicitar foco](https://developer.android.com/develop/ui/compose/touch-input/focus/request-focus) | FocusRequester deve estar ligado ao alvo e ser acionado por evento/efeito; retorno entre containers pode restaurar foco do filho. | Restaurar um destino vivo após composição, sem disputa permanente entre raiz e filhos. Não pressupor disponibilidade de APIs novas na versão Compose deste projeto. |

Estas fontes descrevem contratos de interação e recomendações de plataforma. Não constituem inspeção visual dos dashboards atuais de Xbox/PS5/Steam, nem comprovam que o app já atende a todos os critérios.

## Achados priorizados

### P1 — WIP de chat pode abrir uma tela depois que a intenção mudou

No caminho principal, `MultiplayerHubScreen.kt`, função `openPreGameServerChat`, aproximadamente linhas 931–949, dispara `scope.launch` para consultar o diretório Kaillera. Após a suspensão, altera `statusBanner` e `activePreGameChatTarget` sem revalidar servidor, aba, modal ou intenção. Não há referência de Job/generation dedicada. SELECT repetido pode deixar várias consultas pendentes; mudança de aba/servidor enquanto a consulta demora pode resultar em chat tardio sobre outro fluxo.

Correção proposta: registrar Job/generation e intenção inicial, coalescer ou cancelar consultas anteriores e revalidar servidor/aba, lifecycle e ausência de outro modal antes de publicar. Cancelar em saída/alteração do contexto; limpar estado de carregamento também em erro/cancelamento. Não ingressar em salas reais para testar isto: usar um diretório falso suspenso e trocar de contexto antes da resposta.

### P1 — raiz de Jogar intercepta comandos destinados a filhos

Na worktree de revisão, `TVThemedFrontend.kt:672–678` libera comandos ao filho somente quando `settingsFocused`. O preview pai consome setas em `680–773` e confirmação em `775–795`, acionando `activeEntry`. Há outros filhos focáveis, por exemplo a linha de jogo com `onFocusChanged`, `tvConfirmKeyAction`, `focusable` e `clickable` em `2357–2387`. O preview ancestral roda antes do handler do filho. Adicionar mais botões focáveis sem ajustar essa regra mantém risco de A agir sobre a seleção virtual em vez do alvo real.

Correção proposta: declarar o contrato de foco de cada tema. Quando a raiz for o alvo real, operar sua seleção virtual; quando um filho possuir foco, deixá-lo receber setas e confirmação. Preservar atalhos globais explícitos e bloqueio por diálogo. A implementação deve sincronizar seleção por foco dos cards, para que X/opções e o painel de detalhes continuem referentes ao mesmo jogo. Não basta trocar toda navegação para foco nativo: temas 3D usam seleção virtual e precisam continuar acessíveis.

### P2 — efeitos concorrentes de foco ao trocar aba/servidor no Multiplayer

Na worktree de revisão, `MultiplayerHubScreen.kt:403–413` tenta focar item/header após um frame ao mudar aba ou fechar modal. Outro efeito, `511–533`, zera seleção/scroll e solicita foco na raiz ao mudar aba/servidor. São duas autoridades para a mesma transição. A raiz tem saída por setas (`936–941`), portanto isto não prova uma prisão de foco; pode, porém, deixar a tela sem um alvo de ação real inicialmente focado ou tornar a posição inicial dependente da ordem dos efeitos.

Correção proposta: uma única restauração após atualização dos dados/layout, escolhendo item vivo, cabeçalho quando vazio e raiz só como último recurso. Evitar roubar foco do cabeçalho durante refresh. Validar troca de abas com lista vazia, lista longa e modal fechado por B.

## Proteções já presentes e que devem continuar

- Multiplayer entrega setas e A/Enter aos filhos quando `!rootHasFocus` (`943–947` na base); linhas atualizam seleção ao receber foco (`1669–1670`, `1709–1710`, `1785–1786`).
- O fallback da raiz usa `moveFocus` quando não há linha disponível (`936–941`), em vez de movimentar apenas um índice invisível.
- Refresh verifica modal/servidor/foco após frame antes de restaurar lista (`460–486`).
- `anyModalOpen` inclui o novo chat no WIP, suspendendo atalhos de fundo. Isso não substitui cancelamento da consulta assíncrona que abre o chat.
- Confirmação é executada no KeyUp não cancelado; não reintroduzir ações simultâneas em Down/Up ou escape do Up para a tela anterior.
- B não deve iniciar uma partida nem executar opção destrutiva; sair na raiz continua exigindo a confirmação já prevista pelo projeto.

## Critérios práticos para o polimento

1. De cada tela: alcançar opções, listas, filtros, busca e retorno somente com D-pad + A/B. Atalhos aceleram ações, mas não devem ser a única rota.
2. Mostrar um único alvo inequívoco: mover foco, confirmar e verificar que a ação pertence ao mesmo alvo. Repetir em cards, cabeçalho e botões auxiliares.
3. Testar tecla mantida, cancelamento de evento, alternância rápida de aba e resposta de rede atrasada. Nenhum modal deve surgir após abandono da intenção.
4. Testar lista vazia/erro/carregando e retorno de senha/IP/chat; manter teclado na tela acessível e ações Cancelar/Confirmar alcançáveis.
5. Distinguir lista linear de grade ao definir loop. Atingir borda de grade não deve surpreender com salto para uma ação distante.
6. Preservar escolhas, saves, perfil de desempenho, molduras, arte aprovada e clock GL; navegação não exige alterar emulação.

## Limites

Não foram produzidas nem contestadas capturas de tela. Não houve build, Gradle, instalação, controle físico, TV/celular, gameplay ou acesso a sala pública. Achados de runtime são riscos derivados do fluxo de código, com prioridade para reprodução por testes locais. Apenas este relatório foi escrito; arquivos de produção foram preservados.

## Revisão da candidata 1.17.8

Revisão posterior no mesmo dia, durante build coordenado pelo responsável. O P1 de interceptação da raiz de Jogar foi tratado no código candidato: `libraryRootFocused` diferencia foco real da raiz; setas/A/Enter são entregues aos filhos; filtros têm alvos reais e contorno próprio; X/Y não agem sobre jogo em segundo plano enquanto filtro/Opções têm foco. Cima na primeira linha ou carrossel solicita foco no filtro selecionado após scroll e frame; Baixo retorna à biblioteca. B no filtro/Opções retorna à raiz. A navegação virtual das grades usa limites espaciais de `HubDirectionalNavigation`, e as linhas Netflix não saltam para a outra extremidade. Não identifiquei novo bloqueador por leitura desses caminhos.

Na Locadora candidata, `main.js` usa `focusElement` para a busca TV e `refreshFocus` após atualizar downloads/Biblioteca. As ações de Biblioteca agora têm identidade por console + URI + ação, distinguindo detalhes de exclusão. Isto permite ao motor de foco restaurar o documento após substituir DOM, sem depender do índice da linha. A suíte final de `tools/validation/locadora-controller/test_controller_navigation.mjs` possui **16 testes**, todos reexecutados com sucesso por esta revisão independente; `node --check` de `main.js` também passou. São verificações de lógica com dublês de layout, sem comprovação física.

Na leitura final de Kotlin, `InitialHubScreen.kt:1360` captura `gridMaxHeight` dentro do escopo correto de `BoxWithConstraints`, antes de utilizá-lo na grade (`1422`). O tratamento de B/Back da Central encaminha a `onRequestExit` (`675–679`), preservando a responsabilidade do chamador pelo fluxo de saída. A leitura final destes ajustes e de JS não encontrou novo bloqueador. Isto não substitui a compilação/lint executados pelo integrador.

Evidências adicionais **informadas pelo integrador**, sem reprodução independente nesta revisão: total de **59 verificações Node** (51 Node + 1 TV + 1 mobile + 6 atalhos). No navegador, o integrador confirmou que Biblioteca inicia no primeiro botão de detalhes; Baixo vai ao próximo jogo; Direita alcança Excluir na mesma linha; a confirmação começa em Cancelar; Escape retorna à origem. Nenhum arquivo foi excluído nesse teste. Evidência de navegador não comprova controle físico, Android WebView ou TV.

**Multiplayer WIP não foi integrado nesta candidata.** O arquivo do chat paralelo foi preservado; permanecem as recomendações P1 de intenção assíncrona do chat e P2 de restauração concorrente de foco descritas acima. Não atribuir à release 1.17.8 a correção desses achados. Nenhum Gradle foi executado por esta revisão independente e nenhum arquivo de produção foi modificado.
