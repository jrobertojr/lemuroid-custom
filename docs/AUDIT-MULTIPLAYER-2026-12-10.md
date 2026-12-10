# Auditoria da interface Multiplayer — 10/12/2026

Estado original: diagnóstico para aprovação. Após autorização, correções e limites estão em [MULTIPLAYER-POLISH-2026-12-10.md](MULTIPLAYER-POLISH-2026-12-10.md). O texto abaixo conserva as evidências do diagnóstico anterior às alterações.

## Escopo e evidências

Revisão do código local atual de `MultiplayerHubScreen`, `MultiplayerChatScreen`, `KailleraRoomLobbyScreen`, `KailleraProtocol`, seleção/configuração de servidor e lançamento de jogo. Há alterações locais de outra sessão, inclusive integração N64 e contratos de multiplayer; foram preservadas. Este relatório não certifica um APK com essas alterações.

Skills utilizadas: `design-game-studio:game-ui-frontend` e `design-game-studio:debug-game`, com suas referências de acessibilidade e classificação de evidências. O pedido do usuário limita o trabalho a diagnóstico e aprovação posterior de correções.

Foram executadas 12 verificações de condições no código e duas demonstrações do fluxo lógico (porta e limite do histórico). Elas confirmam estruturas/ramificações descritas abaixo, **não são testes de execução Compose, emulação ou rede**. Não houve acesso a salas públicas, envio de mensagens, download de ROM ou alteração de preferências/saves.

O Moto G54 foi detectado por USB, com outro aplicativo em uso; não foi tomado o controle da tela. Não houve reprodução visual nesta rodada, TV TCL, controle físico ou partida entre aparelhos. Recortes, tamanho percebido e foco em execução permanecem pendentes. As prioridades abaixo refletem impacto e confiança do rastreamento estático.

Distinção importante: o **chat do servidor** (`MultiplayerChatScreen`) e a **sala de espera da partida** (`KailleraRoomLobbyScreen`) são implementações diferentes. Correções já existentes na primeira não estão integralmente presentes na segunda.

## Problemas de prioridade alta

### MP-01 — A porta personalizada é ignorada ao hospedar por IP direto

- Evidência: `MultiplayerHubScreen.kt:790`, `:816` e `HubConfigManager.kt:227`.
- O fluxo lê a porta salva, mas só a usa quando conecta como cliente. Para hospedar com host vazio, utiliza `activeServer.relayPort`, fixada em 55435 no preset Direto.
- Exemplo lógico conferido: configurar 60000 → hospedar usa 55435; conectar como cliente usa 60000. A tela pode instruir o amigo a usar a porta errada.
- Correção proposta: resolver uma única porta efetiva para host/cliente direto, usá-la no config, resumo e mensagens; conferir o listener real e qualquer fallback de bind.
- Aprovação/teste: host numa porta não padrão e cliente na mesma porta, sem tráfego público; porta inválida deve produzir erro claro.
- Confiança: alta no fluxo de configuração; socket real ainda não exercitado nesta rodada.

### MP-02 — Na sala Kaillera, A/Enter pode enviar a frase errada e repetir envios

- Evidência: `KailleraRoomLobbyScreen.kt:249`, `:272` e `:604`.
- A raiz intercepta A/OK/Enter no pressionamento e chama `sendQuickPhrase(selectedPhraseIndex)` independentemente do filho focado. Não há filtro de `repeatCount`. Os itens/botões também são clicáveis e podem possuir foco próprio.
- Consequência: selecionar um botão com teclado/controle pode enviar a frase selecionada; segurar A pode reenviá-la. Setas também são consumidas pela raiz, inclusive quando um campo filho tem foco.
- Correção proposta: definir autoridade de foco/atalhos para a sala, manter a regra de direcional restrito à lista no modo console e dar aos campos/modais seu consumo próprio. Parear Down/Up e impedir repetição de confirmação, sem enviar nada por eventos órfãos.
- Aprovação/teste: servidor local simulado contando mensagens; A no alvo correto envia uma vez, manter pressionado não multiplica envios, campos preservam edição.
- Confiança: alta no caminho de entrada; reprodução Android pendente. O chat do servidor já tem proteções diferentes, que devem ser preservadas.

### MP-03 — Consultas canceladas no segundo plano não são retomadas no Hub

- Evidência: `MultiplayerHubScreen.kt:444` e `:539`.
- ON_STOP cancela consultas de salas e pings, mas o observador não trata ON_START/ON_RESUME. O efeito que dispara consultas depende de servidor/aba, não da retomada.
- Consequência condicional: se a Activity mantiver a composição, voltar com a mesma aba/servidor não reinicia a consulta cancelada. Pode mostrar lista antiga ou vazia como se estivesse pronta. Não afirmar que todo retorno falha: recriar a composição pode disparar novo efeito.
- Correção proposta: atualização ligada à sessão visível, com cancelamento real e retomada controlada; preservar lista/seleção e evitar consultas duplicadas. Não retomar downloads automaticamente sem uma política própria.
- Aprovação/teste: minimizar durante consulta lenta e voltar, repetir com mesma Activity e com recriação; nenhuma resposta antiga deve substituir o contexto novo.
- Confiança: alta na ausência do gatilho; manifestação exata depende do lifecycle.

### MP-04 — A sala de espera Kaillera não acompanha o lifecycle da Activity

- Evidência: `KailleraRoomLobbyScreen.kt:144–179`.
- A sessão inicia por LaunchedEffect e fecha no descarte da composição; não há observador de ON_STOP, ao contrário do chat do servidor.
- Consequência: com a composição mantida, a conexão pode continuar em segundo plano. Um START_GAME recebido pode disparar handoff/abertura de partida sem verificar se a tela está em primeiro plano.
- Correção proposta: especificar política de saída/retorno do lobby e guardar o início de partida pelo lifecycle. Não fechar/reutilizar uma instância terminal nem tentar retomar estado de partida antigo silenciosamente.
- Aprovação/teste: servidor local envia início enquanto app está parado; confirmar que não abre jogo em segundo plano, não vaza socket e explica a reconexão necessária.
- Confiança: alta no ciclo de vida ausente; comportamento Android em execução pendente.

### MP-05 — Perda silenciosa de UDP pode manter aparência de sala conectada

- Evidência: `KailleraProtocol.kt:992–1017` e `:1668–1690`; limitação anterior em `MULTIPLAYER-NAVIGATION-DIAGNOSIS-2026-12-02.md`.
- Há prazo de login e, na sessão de jogo, timeout condicionado a `inGame`. No lobby o envio periódico de keepalive não comprova resposta recebida; não foi identificado ali prazo equivalente de confirmação da conexão ociosa.
- Consequência: queda silenciosa pode deixar a sala esperando jogadores/host, sem distinguir sessão válida de rede sem confirmação. Isso não prova que a conexão permaneceu válida.
- Correção proposta: investigar confirmação compatível com os servidores e expor estados “conectando”, “confirmada”, “sem confirmação” e “desconectada”, com ação de reconectar. Não inventar mensagens de protocolo ou marcar ociosidade legítima como queda só porque não há chat.
- Aprovação/teste: servidor local em silêncio, bloqueio de tráfego após login, servidor ocioso legítimo e reconexão. Medir sem prometer rede infalível.
- Confiança: alta como limitação estrutural já documentada; perda real não reproduzida nesta rodada.

## Problemas de prioridade média

### MP-06 — Trocar a rede em Criar expulsa o usuário para Salas

- Evidência: `MultiplayerHubScreen.kt:944` chama `activateServer(target)`; `:895` fixa `activeTab = ROOMS`.
- Consequência: L2/seleção de protocolo durante criação muda de tarefa, perde o contexto de navegação e dispara busca de salas em vez de continuar escolhendo o jogo.
- Correção proposta: separar escolha de rede da navegação; continuar em Criar, recalcular lista compatível e preservar seleção quando possível.
- Confiança: alta, fluxo direto no código.

### MP-07 — Tentar entrar com ROM divergente descarta a senha digitada

- Evidência: senha normal em `MultiplayerHubScreen.kt:659`; alternativa `onForceJoinLocal` em `:1527` monta nova sessão com `roomPassword = ""` em `:1560`.
- Consequência: numa sala protegida, após identificar divergência de ROM e escolher a tentativa local, a sessão perde a senha anteriormente fornecida.
- Correção proposta: primeiro rever se a tentativa deve existir quando há incompatibilidade comprovada; uma divergência conhecida deve ser explicada, não contornada. Para caminhos legitimamente permitidos, transportar a credencial apenas em memória no contexto da mesma intenção de entrada.
- Confiança: alta no descarte; não houve autenticação pública para reproduzir.

### MP-08 — Detalhes roláveis da TV não têm meio de rolar pelo controle

- Evidência: `MultiplayerHubScreen.kt:1075`, `:1632`, `:2064` e `:2092`.
- Direcional é consumido para a lista; painel direito contém `verticalScroll(inspectorScroll)`, mas não recebe um alvo navegável ou comando para esse scroll. Não foi encontrado vínculo de analógico direito nessa tela.
- Consequência: quando os detalhes excedem a altura, toque pode rolar, mas o controle não alcança o restante. O problema depende da altura/texto; não há screenshot atual que comprove qual trecho fica cortado.
- Correção proposta: detalhes em modal por atalho, ou rolagem contextual por analógico direito/ação alternativa, mantendo o direcional esquerdo na lista conforme sua preferência.
- Confiança: alta no caminho de acesso ausente; corte visual específico pendente.

### MP-09 — Histórico e lista de frases da sala de espera têm falhas de rolagem

- Evidência: `KailleraRoomLobbyScreen.kt:189`, `:582` e `KailleraProtocol.kt:861`.
- O histórico segue `chatMessages.size`, mas o buffer limita-se a 120 mensagens. Após esse limite o tamanho fica igual e o efeito não acompanha novas mensagens. Antes do limite, novas mensagens puxam a rolagem sem preservar leitura manual.
- A lista de frases não liga estado/rolagem a `selectedPhraseIndex`; a raiz muda o índice e consome setas, sem garantir que a frase selecionada continue visível.
- Correção proposta: seguir o último ID apenas quando o usuário estiver acompanhando o fim; estado próprio para rolar a frase escolhida. Dar acesso ao histórico sem violar a navegação principal por lista.
- Aprovação/teste: mais de 120 mensagens, leitura antiga preservada e seleção de todas as frases em uma janela baixa.
- Confiança: alta nas condições; testes de rolagem Android pendentes.

### MP-10 — Girar o celular muda funções disponíveis e pode perder o formulário

- Evidência: `MultiplayerHubScreen.kt:197–238`, `:1271`, `:1275` e `:1343`; Activities principais não declaram tratamento manual de rotação no manifesto.
- Qualquer paisagem usa o layout console, mesmo num telefone estreito. A busca é passada apenas ao layout móvel em retrato. A implementação usa `remember` para aba, filtros e opções de criação, sem restauração própria desses valores.
- Consequência: pesquisa deixa de ser acessível em paisagem; numa recriação da Activity, aba/filtros/opções podem reiniciar. Também há risco de densidade excessiva, que precisa de captura visual atual.
- Correção proposta: layout por espaço disponível e tipo de entrada, com paridade funcional; salvar estado leve adequado. Não persistir senha de sala indiscriminadamente nem tentar restaurar sockets pelo saved state.
- Confiança: alta na diferença de interfaces/ausência de restauração local; sequência completa de rotação pendente.

### MP-11 — Acesso incompleto com controle remoto simples de TV

- Evidência: `MultiplayerHubScreen.kt:1669`, `:1738`, `:2372` e `:3528`.
- Abas e filtros não recebem foco; acesso principal usa L1/R1/X/Y/L2/R2/SELECT/START. MENU oferece abas/IP/apelido, mas não inclui filtros, ordenação, atualizar ou chat; MENU também não existe em todo controle remoto.
- Consequência: funciona como proposta de gamepad, mas algumas ações ficam inacessíveis no remoto com somente direcional/OK/Voltar. É uma lacuna de compatibilidade, não motivo para remover sua regra de direcional restrito à lista.
- Correção proposta: menu de ações completo com uma entrada alcançável no remoto, mantendo os atalhos do gamepad. Definir o gesto/atalho junto ao usuário se exigir mudar a regra atual.
- Confiança: alta na cobertura de ações; modelo de remoto concreto não testado.

### MP-12 — “NETPLAY OK” é exibido sem validar compatibilidade real

- Evidência: `MultiplayerHubScreen.kt:2216` e `:2932`.
- O selo deriva de uma lista de sistemas sem savestate, não de uma confirmação de core/ABI/estado/ROM/rede. O launcher pode bloquear núcleos experimentais posteriormente, inclusive nas alterações locais atuais.
- Consequência: a tela parece aprovar uma configuração que pode ser recusada ao abrir o jogo.
- Correção proposta: distinguir suporte potencial, configuração indisponível e sessão efetivamente validada. “ROM LOCAL” já é candidato por nome e deve continuar explicitando que CRC não foi verificado; não substituir isso por garantia de compatibilidade.
- Confiança: alta na regra do selo; detalhes da integração N64 de outra sessão continuam em andamento no estado local analisado.

## Melhorias adicionais e riscos visuais a validar

1. **Atualizar zera seleção:** `MultiplayerHubScreen.kt:502` e `:512` retornam ao índice 0 mesmo quando a mesma sala ainda existe. Preservar por ID; se desaparecer, escolher vizinho previsível. O reorder de ping já tenta preservar ID e deve ser conservado.
2. **Atalhos de formulários sem Down correspondente:** START nos diálogos de senha/IP e Enter no apelido confirmam por KeyUp sem o rastreador usado por `ModalActionButton` (`:3658`, `:3766`, `:3947`). Risco de soltura residual atravessar a abertura do modal. Reproduzir com eventos pareados/orfãos e foco antes de afirmar ocorrência no aparelho.
3. **Porta inválida é corrigida silenciosamente:** campo aceita até cinco dígitos, usa fallback em branco e armazenamento limita para 1–65535 (`:3769`, `HubConfigManager.kt:968`). Informar erro no campo é mais previsível que transformar 99999 em 65535 sem aviso.
4. **Ping do catálogo não é qualidade comprovada de partida:** `MultiplayerRomSyncManager.kt:528` mede tempo de conexão TCP, que pode incluir DNS, e presets usam a mesma sondagem. Indicar como estimativa de acesso ao destino, sem prometer RTT entre jogadores, jitter ou estabilidade UDP. Manter o acerto existente de sondar o destino real de conexão.
5. **Notificações podem desaparecer cedo:** banner tem prazo único de 3,5 s (`:377`), inclusive para falhas e instruções longas. Tornar erro acionável/persistente e progresso separado, sem cobrir cabeçalho. Sobreposição atual precisa de captura.
6. **Densidade/legibilidade:** duas colunas 58/42%, várias faixas superiores, texto de 10,5–12,5 sp e chips pequenos; botões de ação têm 42 dp. Na sala Kaillera há três colunas. Medir 960×540/1280×720, TV a distância e celular paisagem com fontes ampliadas. Não declarar corte/contraste reprovado sem medir a renderização.

## Acertos que devem ser preservados

- Chat do servidor possui autoridade de foco, histórico com identidade da mensagem e recriação do cliente após ON_STOP/ON_START.
- Consulta assíncrona de entrada/chat possui tokens e checagens de contexto em caminhos importantes; não remover essas guardas.
- A tela já separa ROM candidata de CRC confirmado em parte dos detalhes e verifica core/ABI antes de determinadas entradas.
- Diálogos e ações compartilhadas já possuem tratamento pareado em vários pontos. Completar lacunas, sem trocar todos os handlers por captura global.
- Download, pasta global, namespace de saves e escolhas de emulação não devem ser alterados para polir a interface.

## Ordem sugerida para aprovação

**Lote A — funcionamento:** MP-01 a MP-07, priorizando porta, entrada, lifecycle e estado de conexão. Exigir cenários locais reproduzíveis, sem chat público.

**Lote B — navegação e informação:** MP-08 a MP-12, preservação da seleção e proteção dos formulários. Manter direcional/analógico esquerdo nas listas, conforme sua preferência.

**Lote C — apresentação:** somente após capturas reais em TV/mobile, ajustar espaço, hierarquia, tamanho e banners. Apresentar exemplo visual se a organização mudar de forma relevante.

Não publicar release antes de corrigir o lote aprovado e registrar testes/limitações. Não prometer que todos os servidores estarão disponíveis ou que nenhuma conexão cairá.

## Pesquisa online utilizada

- [Android TV — navegação e controles básicos](https://developer.android.com/training/tv/get-started/navigation): previsibilidade e acesso com direcional/seleção/voltar; orienta MP-08/11.
- [Android — foco no Compose](https://developer.android.com/develop/ui/compose/touch-input/focus): foco explícito e navegação coerente; orienta MP-02/09.
- [Android — estado salvável](https://developer.android.com/develop/ui/compose/state-saving): restauração diante de recriação; orienta MP-10.
- [Android — corrotinas e lifecycle](https://developer.android.com/topic/libraries/architecture/coroutines): composição não equivale à visibilidade da Activity; orienta MP-03/04.
- [Xbox Accessibility Guideline 112 — navegação](https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/112) e [120 — comunicação](https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/120): consistência e acesso às funções de comunicação. Páginas consultadas são arquivos; não representam certificação de acessibilidade do app.
- [Libretro — início do Netplay](https://docs.libretro.com/guides/netplay-getting-started/): encontrar uma sala no catálogo não comprova que sua porta esteja acessível; relay e senha fazem parte do fluxo. Não extrapolar disponibilidade do diretório para estabilidade da partida.

## Limite do diagnóstico

Os defeitos acima foram identificados por rastreamento do código e verificação de condições, com confiança indicada. Não há evidência nova de execução da tela, captura atual, rede pública ou controle físico. A futura correção deve incluir reprodução dos cenários antes/depois; builds e provas anteriores não cobrem automaticamente a sala de espera ou este estado local.
