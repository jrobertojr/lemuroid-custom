# Diagnóstico — Locadora e Multiplayer

## Escopo

Continuação da pesquisa e do polimento da 1.17.8, priorizando os pontos indicados pelo usuário: grade, filtros e diálogos da Locadora, além do Multiplayer. Base publicada: 0b4dfab. O trabalho de Multiplayer já existente foi preservado no checkpoint local 8e142a5 antes da revisão; esta candidata integra esse trabalho com as correções abaixo.

## Problemas encontrados e tratamento no código

| Problema | Tratamento |
| --- | --- |
| Raiz do chat capturava A/Enter e setas de botões/campo de texto; podia enviar a frase selecionada ao tentar outra ação. | Foco nativo nos alvos; A/OK/Enter/NumPadEnter ativa o botão focado. Campo conserva edição e cursor. Contorno branco identifica foco real. |
| Histórico do chat inacessível ao controle. | Área focável com Cima/Baixo para rolar e laterais para voltar às ações. Novas mensagens não devem puxar a leitura do histórico. Último ID dispara atualização mesmo após o buffer atingir seu limite. Acompanhamento automático só é retomado no fim e sem rolagem em andamento; recorte impede linhas de pintar sobre o cabeçalho. |
| Consulta de chat podia abrir tela após mudar aba/servidor, mover seleção ou sair. | Job cancelável, token de intenção, coalescência de repetição, validação de aba/servidor/seleção/modal/lifecycle antes de publicar; cancelamento em ON_STOP e descarte. Seleção regional respeitada. |
| SELECT em Criar/Servidores podia associar uma sala de fundo ao índice de outra lista. | Somente Salas pode fornecer roomToJoin; fora dela abre chat do servidor sem sala implícita para START/Jogar. |
| Dois efeitos disputavam foco ao trocar abas/servidores. | Uma autoridade solicita foco após composição; lista vazia tem fallback no cabeçalho. Refresh só pede retorno à lista quando a origem ainda é lista/raiz e não há modal. |
| Voltar por gesto Android podia sair direto à Central. | BackHandler local: cancelar consulta pendente, retornar de Criar/Servidores a Salas e de Salas à Central. Chat/composição de mensagem têm seu próprio retorno. |
| Soltar tecla sem Down correspondente ou cancelar evento podia confirmar ação. | Rastreamento Down/Up pareado na raiz, botões e modais, descartando cancelamento e soltura órfã; teclado numérico padronizado. |
| Fallback B da Activity de TV voltava ao receber apenas KeyUp, sem pressionamento correspondente. | Mesma proteção da Activity móvel: Down/Up e downTime pareados, cancelamento e reset na perda de foco/pausa. Defeito reproduzido no celular executando a Activity de TV. |
| Socket de chat podia continuar ao colocar app em segundo plano. | Fecha em ON_STOP, cria novo cliente na retomada e encerra no descarte; não tenta reiniciar uma instância fechada. |
| WIP aceitava estados binários entre plataformas diferentes por nome do console. | Restaurada exigência de platformMagic igual quando há sincronização por estado; removida inferência por console. Teste de protocolo com plataforma igual e rejeição de tamanhos diferentes com mesma ordem de bytes. |

A verificação conservadora de estados é uma limitação consciente: o [RetroArch consulta quirks de serialização do core](https://raw.githubusercontent.com/libretro/RetroArch/master/network/netplay/netplay_frontend.c). O frontend deste app não recebe esses quirks via LibretroDroid; não pode deduzir portabilidade a partir de SNES/NES/Arcade. Unserialize aceitar bytes também não comprova determinismo entre plataformas.

## Locadora: verificação adicional

Usada a interface real no navegador 1280×720, com bridge, armazenamento e documentos locais simulados:

- Quatro movimentos para baixo atravessaram o lote inicial de 24 para 48 cards, mantendo seleção no primeiro jogo da próxima linha (Aerobiz).
- Atalho H alterou Todos para Não baixados sem perder Aerobiz nem a janela de 48 itens. H é o equivalente de teclado do atalho SELECT/View/Share/−; não constitui teste físico desse botão.
- Detalhes abriu no botão Baixar. H durante o modal não alterou o filtro de fundo nem acionou download. Escape devolveu foco ao mesmo Aerobiz.
- A rodada anterior da 1.17.8 conferiu Biblioteca, Cancelar inicial em exclusão e retorno ao mesmo documento/ação.

Nenhuma ROM foi baixada ou arquivo real excluído. Captura com dados demonstrativos em `build/controller-polish-20261201/locadora-filter-return-demo.png`.

## Validação e limites

Resultados de build/testes e publicação serão registrados em `docs/RELEASE-1.17.9.md` e `build/multiplayer-navigation-20261202`.

O Moto G54 conectado por USB recebeu a atualização sem limpeza de dados. A instrumentação usa a Activity de TV e a composição real de chat no Android, servidor UDP em 127.0.0.1 e teclas virtuais; examina o foco real pela semântica Compose e a posição de rolagem. O simulador envia 170 mensagens (mais que o limite de 150), sem sala/jogo. Valida foco, histórico, composição/cancelamento, A sobre Voltar, B pareado e soltura órfã; não deve enviar nenhuma mensagem de chat. Resultado final registrado na release e no log nativo. A preferência de tema é comparada antes/depois.

Não houve TV, controle físico, gameplay, áudio audível ou acesso a salas públicas. Testes de rede são loopback local com servidores simulados; não provam estabilidade sustentada nem compatibilidade entre todos os cores/ROMs/opções. O teste nativo no telefone não equivale à experiência na TV nem a um controle físico.

Limitação ainda aberta na revisão independente: uma perda silenciosa da rede UDP no lobby Kaillera pode deixar o status “Conectado” até sair/reconectar, pois não foi comprovado um mecanismo de confirmação periódica compatível com todos os servidores. Não foi inventado heartbeat no protocolo. A queda de uma partida também não é retomada silenciosamente com estado antigo. Não prometer conexão que nunca cai ou navegação perfeita em todos os temas.

Perfis de desempenho, seleção de núcleos, molduras, saves e artes aprovadas foram preservados. As melhorias de chat/protocolo do trabalho existente foram integradas após revisão; a nova política de portabilidade de estados foi corrigida conforme descrito acima.
