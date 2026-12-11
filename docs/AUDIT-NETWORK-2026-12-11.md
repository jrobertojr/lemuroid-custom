# Auditoria de rede — 11/12/2026

Base: checkpoint publicado 1.17.27; revisão estática de Multiplayer/Kaillera/Netplay/PPSSPP Ad-Hoc e testes de regressão locais. Nenhum aparelho foi instalado/alterado, nenhuma sala pública foi acessada e nenhuma mensagem externa foi enviada. A execução de Gradle e a consolidação das evidências pertencem ao agente coordenador.

## Falhas comprovadas e correções

1. **Chat Kaillera com mais de um login na mesma instância.** `KailleraLobbyChatClient.start()` verificava apenas `closed`, enquanto o cliente de partida já possuía trava de início. Chamadas repetidas criavam sockets/logins concorrentes; o campo compartilhado podia ser sobrescrito e o `finally` de um trabalho fechar o transporte de outro. Adicionado CAS de início único, ownership local e fechamento incondicional do socket criado pelo trabalho. Reconectar continua exigindo nova instância, sem reaproveitar sequência/cache antigos.
2. **Fechamento durante DNS/criação/publicação de sockets.** O fechamento podia ocorrer antes de um socket recém-criado ser publicado no campo da sessão. Corrigidas verificações após publicação nos transportes Kaillera, listener TCP, cliente TCP, UDP rápido e servidor de compartilhamento ROM. Os blocos `finally`/`use` mantêm ownership local mesmo quando publicação e cancelamento disputam execução.
3. **Host conservava conexões ainda não admitidas.** `close()` conhecia os jogadores já registrados em `peers`, mas não sockets em `accept`/handshake ou em conexão de dados do relay. Um cliente sem NICK podia manter leitor e descritor até o timeout de 15 s; conexões de dados ainda sem limite de leitura podiam permanecer fora do gerenciamento. Há agora registro concorrente dos sockets pendentes, aquisição antes de lançar o trabalho e transferência de ownership somente após admissão, com verificação de encerramento. O fechamento libera pendentes imediatamente e conserva o fechamento com prazo para jogadores admitidos. O servidor de transferência ROM registra o socket aceito antes de lançar sua coroutine; seu `finally` remove e fecha o transporte, inclusive quando o scope é cancelado antes do trabalho executar.
4. **Sockets de relay sem garantia de fechamento.** Falhas em `connect`/escrita antes de entrar em `runHostPeerSession` eram engolidas por `runCatching` e deixavam o socket sem `finally`. Controle agora é publicado antes de conectar e sempre fechado localmente; dados usam `Socket.use`, mais o registro de pendentes.
5. **Contêiner de estado inválido era enviado ao desserializador nativo.** O parser anterior retornava os bytes completos do contêiner NETPLAY como se fossem estado bruto quando MEM estava ausente/truncado; somas Int de comprimento externo também podiam transbordar. Novo parser puro distingue estado bruto de contêiner reconhecido, exige versão suportada, MEM não vazio/único e END completo, valida alinhamento e comprimentos unsigned com Long antes de copiar. Falha encerra sincronização com motivo explícito, antes de chamar o núcleo. Tamanho declarado sem zlib também precisa coincidir com o recebido; tamanho inválido não permite ignorar descompressão negociada.

## Regressões acrescentadas

- Loopback RetroArch: host responde ao pre-header, cliente retém NICK e o teste exige EOF/reset até 2 s após fechar host. O pre-header observado comprova que accept/corrotina executaram antes do encerramento, evitando teste que passasse apenas por conexão ainda na fila do kernel.
- Fixture UDP Kaillera existente: chamadas repetidas de `start()` devem manter exatamente uma porta/login e preservar chat/quit válidos.
- Parser: extração MEM exata com extensões/alinhamento e estado bruto; todos os truncamentos após reconhecer NETPLAY, versão desconhecida, MEM vazio/ausente/duplicado, comprimentos unsigned e overflow.

**Estado da validação:** código e testes entregues ao coordenador para execução JVM/build/lint centralizada. Nenhum resultado desta rodada é declarado aprovado antes dessa execução. Ver relatório consolidado e XML dos testes para o resultado final.

## Comportamentos preservados e limites

- CRC, núcleo, ABI/platformMagic, autenticação, ordem NICK/PASSWORD, sequência de INPUT, frames/lockstep e protocolo de keepalive não foram flexibilizados.
- Não foi inventado heartbeat nem reconexão de partida com estado antigo. Silêncio UDP de lobby permanece sinalizado como confirmação incerta, em vez de sucesso garantido ou desconexão arbitrária.
- O catálogo/PPSSPP usa resposta limitada; parser de jogos e as configurações per-session foram inspecionados, sem mudança de servidor/configuração de emulação por conjectura.
- Os testes JVM de loopback não medem jitter real de Wi-Fi/NAT, perda prolongada, multiplayer de emulação nativa ou interoperabilidade entre versões de cores. Gameplay entre aparelhos e estabilidade sustentada continuam pendentes.
- DNS de `InetAddress`/I/O bloqueante pode depender do timeout da plataforma; as correções asseguram fechamento quando o socket existe/publica, não tornam DNS instantaneamente cancelável.
- Nenhuma rede pode ser declarada infalível. Melhorias nesta rodada são correções de ownership, encerramento e validação, sem alegação de ganho de FPS ou conexão que nunca cai.

## Fonte primária consultada

[RetroArch — netplay_frontend.c](https://github.com/libretro/RetroArch/blob/master/network/netplay/netplay_frontend.c), consultado em 11/12/2026: marcador NETPLAY, versão 1, blocos MEM/END e alinhamento de oito bytes; estado bruto é distinto de contêiner inválido e versões não reconhecidas são recusadas. A especificação existente foi mantida; a mudança evita entregar contêiner inválido ao núcleo nativo.
