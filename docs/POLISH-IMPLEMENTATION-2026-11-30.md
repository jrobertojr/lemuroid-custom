# Correções após revisão de produto — 30/11/2026

## Trabalho realizado

Três especialistas e integração central, com revisão cruzada de armazenamento e atualização. As alterações anteriores do projeto foram preservadas. Não houve troca de perfis, molduras, cores, artes ou formatos de saves; não houve publicação de release ou aumento de versão.

- **Armazenamento:** falha ao criar/acessar subpasta não retorna a raiz. Colisão com arquivo e diretório sem escrita geram erro descritivo. Recuperação por biblioteca só aceita uma única árvore SAF legível; preferências explícitas e legadas mantêm precedência.
- **Atualização:** separa versão nova de APK disponível; informa release sem APK e arquitetura incompatível. Seleção usa nomes explícitos de ABI, com preferência por universal antes de ABI secundária. Cache expira em 15 minutos e é reavaliado na Central retomada. Antes do instalador, confere pacote, código crescente, assinatura e ABIs reais do APK. O instalador Android mantém a validação final.
- **Controle/Locadora:** BACK/B cancelado não navega; estado pressionado é limpo na perda de foco/pausa. Saída voluntária com downloads ativos pede confirmação, com continuar como opção inicialmente focada. Registro de transferência evita IDs simultâneos duplicados e início após saída comprometida.
- **Listagens online:** respostas RetroArch e PPSSPP passam pelo limite de leitura de 8 MiB já usado por outros caminhos HTTP.

## Limites preservados explicitamente

Downloads ainda pertencem à Activity. A proteção de saída evita cancelamento acidental, mas não implementa fila persistente, retomada após morte de processo ou continuidade garantida em segundo plano. Não declarar essa pendência resolvida.

Recuperação de pasta legada pode consultar SAF sincronamente em caminhos de UI; mover essa recuperação para IO/cache é melhoria posterior. Uma pasta legada inferida ainda não recebe rótulo próprio no resumo, pois o texto atual também compõe caminhos exibidos.

Atualização publicada requer versionName e versionCode crescentes, applicationId e assinatura compatíveis. Esta rodada não publicou release. Pré-validação de APK não equivale a teste completo de atualização por GitHub.

## Serviços externos

Sondagem HTTP feita nesta máquina/rede, não em todos os aparelhos:

- GitHub releases/latest: HTTP 200, JSON.
- Kaillera raw_server_list2: HTTP 200, texto.
- EA Hub data.json: HTTP 200, JSON.
- MGN status.xml: redirecionamento para HTTPS e HTTP 200, XML.
- RetroArch lobby/list: HTTP 403; HTTPS não respondeu dentro dos limites de sondagem. A repetição com User-Agent RetroArch/1.19.1 teve o mesmo resultado.

Esses resultados medem disponibilidade de endpoints nesta sessão. Não comprovam catálogo válido de todos os fornecedores, download de ROM, autenticação nem partida multiplayer. Não foi trocado o endereço do lobby sem confirmar alternativa funcional. Evidências: build/polish-2026-11-30/endpoint-health.json e retroarch-health.json.

No Moto G54, o teste posterior abriu o catálogo SNES da Locadora com 954 entradas e exibiu a lista de salas do preset Global no Multiplayer. Portanto, a falha da sondagem no computador não deve ser generalizada como indisponibilidade em todas as redes/aparelhos. Não houve entrada em sala, anúncio de sala, download de ROM ou partida.

## Verificação

Resultados finais de build, testes, lint e smoke no celular são registrados abaixo ao concluir a integração. A primeira compilação de testes encontrou acesso ao construtor package-private de DocumentFile no fake; o fake foi movido ao pacote da biblioteca, sem mudança de produção.

O primeiro lint também apontou repeatOnLifecycle alcançável a partir de onResume da TV. A consulta periódica foi substituída por observação de lifecycle com remoção do observer, cancelamento fora de RESUMED e espera pelo tempo restante do cache; não foi suprimido o aviso. Descrições do menu agora aceitam até três linhas e foram conferidas visualmente em retrato.

Integração intermediária aprovada: BUILD SUCCESSFUL em 4 min 9 s, 99 testes JVM (66 app e 33 compartilhados, zero falhas/erros/ignorados), 8 Node e lint com 0 erros/45 avisos. APK assinado v1/v2 instalado por adb install -r no Moto G54/Android 15/ARM64, hash conferido, sem limpar dados. O smoke revelou ainda ausência de retorno B na biblioteca móvel em retrato e navegação vertical da Central presa ao comportamento horizontal; essas correções passaram a integrar a rodada final.

## Resultado final

- Central em retrato agora percorre os cartões com cima/baixo; topo do primeiro cartão permite alcançar a barra superior. Paisagem mantém navegação horizontal.
- MainActivity usa onKeyDown/onKeyUp para o fallback de B somente quando Views/Compose não consumiram a tecla. A correspondência usa tecla, cancelamento e downTime; pausa/perda de foco limpam o estado. Não foi alterada a Activity de emulação.
- Nova execução revelou uma corrida em teste antigo de NetplayFramePacer: o latch liberava a verificação no penúltimo callback, antes de onRequestRender. A espera agora termina no callback final, mantendo asserts e timeout; produção não foi alterada para acomodar o teste.
- **Verificação final: BUILD SUCCESSFUL, 1 min 19 s**, com build, testes app/compartilhados e lint. **99 JVM aprovados**, 0 falhas/erros/ignorados; **8 Node aprovados**; **lint 0 erros/45 avisos**. Nenhuma supressão ou baseline nova.
- APK final assinado verificado e instalado com `adb install -r`, sem desinstalar/limpar dados. SHA256 local e instalado idênticos: `472abadafc917aba2cfb46ff2dbf277ab673ae9a85c4d6b0b75a1bd8017e20c7`. Nome continua 1.17.0-DEBUG; não houve release pública.
- Smoke por teclas ADB no Moto G54: seta para baixo selecionou Locadora na Central vertical; B retornou da biblioteca retrato à Central; no fluxo paisagem B voltou ao seletor de console, sem duplo retorno à Central. Menu de configurações com descrições expandidas conferido. Rotação temporariamente bloqueada para o teste e restaurada para `free`.
- Nenhuma partida foi iniciada. Não houve controle físico, áudio audível, transferência real de ROM ou atualização pelo instalador GitHub. Não se declara todos os temas/servidores/jogos homologados. A confirmação de saída com download ativo ainda requer teste real com transferência, além dos testes/revisão de código.
- A retomada após o usuário pedir continuação encontrou o tema Sala de Consoles, que foi mantido; não foi restaurado Locadora por histórico. Perfis, molduras e cores não foram alterados nesta sessão.

Evidências ignoradas pelo Git: `build/polish-2026-11-30/verification-final.log`, `jvm-summary.json`, `node-tests.log`, `signature-console-final.log`, hashes e capturas de tela. Alterações permanecem no working tree, sem commit.
