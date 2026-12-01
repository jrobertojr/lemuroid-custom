# Multiplayer — estabilidade e interoperabilidade

## Escopo e funcionamento

O app reúne diretórios de salas e implementa clientes próprios dos protocolos RetroArch Netplay e Kaillera. Uma sala aparecer no diretório não comprova que seu anfitrião continua acessível, que há vaga ou que o núcleo e a ROM locais são compatíveis. No RetroArch, o diretório não transporta a partida: a conexão segue para o anfitrião TCP ou para o relay MITM indicado pela sessão.

Foram usadas três frentes reais de análise: Kaillera; seleção/compatibilidade das salas; identidade local e ciclo de vida. A integração, o cliente RetroArch, os testes finais e a publicação ficaram com o agente principal. As alterações anteriores de perfis, Locadora e atualização/saída dos jogos foram preservadas.

## Falhas corrigidas

| Área | Falha | Correção |
| --- | --- | --- |
| Senha RetroArch | PASSWORD era enviado e exigido antes da troca de NICK; um anfitrião oficial pode rejeitar a sequência mesmo com senha correta. | Ordem NICK → PASSWORD → INFO nos dois papéis. |
| INPUT RetroArch | O contador do cliente saltava para o frame recebido do host. O servidor oficial rejeita lacunas com NAK. | Frames consecutivos, recuperação em rajadas limitadas, sem saltar o contador por avanço normal do host. |
| Identidade | CRC desconhecido e versão do núcleo eram substituídos pelos dados do host. O ABI anunciado também podia imitar o remoto. | CRC dos bytes locais no host e cliente, versão desconhecida declarada como tal e ABI real. Sem nova tentativa com ABI forjado. |
| Compatibilidade | Diferença conhecida de núcleo/ROM podia continuar até uma queda genérica. | Recusa explícita antes da sincronização, também pelo anfitrião quando recebe identidade incompatível. |
| CRC | Arquivos maiores que o limite podiam produzir o CRC de um prefixo como se fosse completo. | EOF obrigatório; leitura limitada mais um byte. Descritores/contêineres de disco sem identidade segura retornam desconhecido. ZIP via stream tem orçamento compartilhado e não drena entradas grandes. |
| Conexão | Uma recusa transitória encerrava a primeira tentativa; falhas de escrita podiam ficar ocultas. | Até três tentativas iniciais para recusa/timeout, com espera limitada; socket disponível para cancelamento durante conexão; falha de escrita fecha o transporte e libera o leitor. |
| Estado remoto | A restauração podia falhar e o cliente continuar aparentando sincronia. | Falha de aplicação/descompressão ou estado incompatível encerra a sessão com motivo, sem fingir sincronização. |
| Salas | Existência de endereço de relay podia influenciar seleção/ping mesmo sem sessão; relay incompleto podia cair no endereço direto. | Um destino validado é usado para seleção e ping; MITM exige sessão, endereço e porta válidos, sem adivinhar relay regional. |
| Seleção de jogo | Matching por título podia escolher sistema/núcleo inadequado ou ignorar CRC incompatível conhecido. | Matching considera os sistemas suportados pelo núcleo, ROM candidata, limites de ABI do processo e CRC conhecido. Agrupamento Arcade e alternativas autorizadas foram preservados. |
| Senha da lista | Senha de espectador exigia senha mesmo para ingresso como jogador. | Fluxos distinguidos; senha do jogador é pedida quando a sala a exige. |
| Kaillera | Cache tratava índices como slots físicos; pacotes redundantes fora de ordem alteravam o cache; um conjunto eterno de sequências impedia aceitar dados após wrap de 16 bits. | FIFO com índices lógicos, janela ordenada com gaps e aritmética modular, inclusive após 65.536 sequências. |
| Kaillera | HELLO/login perdidos não eram recuperados corretamente; falha deixava estados/teclas ativos. | Repetição limitada de HELLO e login, deadline de login, origem UDP filtrada e limpeza do socket, entrada e estado da sessão. Lobby ocioso não recebe falso timeout de gameplay. |

## Evidências e limites

Testes de loopback representam um anfitrião externo rigoroso, incluindo NICK/senha, identidade declarada, sequência contínua de INPUT, ausência de pings privados para RetroArch externo e cabeçalho RATS antes do protocolo no relay. Outros testes verificam tentativa inicial recuperável, ROM diferente, restauração rejeitada, múltiplos jogadores, estado comprimido, senha incorreta e entrada analógica. Os testes Kaillera cobrem perdas de HELLO/login, rejeição, timeout, wrap, ordenação e FIFO.

Resultado final dos testes: **151 JVM aprovados** (113 do app e 38 do módulo compartilhado), sem falhas; **20 Node aprovados** na Locadora. Logs e relatórios de validação estão em `build/multiplayer-audit-20261130` e nos diretórios `build/test-results` dos módulos. A primeira compilação informou um erro do cache incremental Kotlin e usou o fallback; terminou com sucesso. A rodada seguinte recompilou e passou os testes da fonte final.

```powershell
.\gradlew.bat --no-daemon --no-configuration-cache :lemuroid-app:testFreeDynamicDebugUnitTest :retrograde-app-shared:testDebugUnitTest :lemuroid-app:lintFreeDynamicDebug -PlemuroidAbis=arm64-v8a -PnoodsAbis=arm64-v8a -Pdesmume2015Abis=arm64-v8a -PdsperateAbis=arm64-v8a
```

Consulta somente de leitura ao diretório público: HTTP retornou 200 com 41 salas; HTTPS atingiu o timeout de 12 segundos no computador. Por isso não foi feita uma troca indiscriminada para HTTPS. Isso não comprova a acessibilidade de cada sala nem gameplay. Resultado em `build/multiplayer-audit-20261130/directory-probe.json`.

Não houve ingresso/anúncio em salas públicas de terceiros, instalação em celular/TV nem partida real entre equipamentos nesta etapa. Loopback e mocks comprovam os cenários programados, não estabilidade irrestrita da Internet.

Continuam exigindo validação real: determinismo e opções iguais entre núcleos, estados binários entre arquiteturas, salas com versões diferentes, latência/perda sustentada e pausa/recriação de Activity. O AAR LibretroDroid 0.14.0 não expõe a versão real do núcleo por `retro_get_system_info`; não foi inventada uma versão para contornar isso. A recriação de Activity não retoma uma sessão consumida automaticamente. Uma partida já desconectada não é religada silenciosamente sem renegociar seu estado.

Não é tecnicamente possível garantir que uma rede, servidor ou anfitrião nunca caia. Trocar o transporte por WebRTC/QUIC ou acrescentar comandos privados a servidores oficiais não resolveria essas incompatibilidades. Foram preservados os protocolos existentes e corrigidas as violações identificadas.

## Referências primárias

- [Protocolo RetroArch](https://docs.libretro.com/development/retroarch/netplay/).
- [Requisitos de netplay](https://docs.libretro.com/guides/netplay-faq/).
- [Implementação RetroArch inspecionada, HEAD f43ff442](https://github.com/libretro/RetroArch/blob/f43ff442d36d3805b947010e87b5b5ca786cd841/network/netplay/netplay_frontend.c).
- [Tipo de sessão no diretório oficial](https://github.com/libretro/netplay-lobby-server-go/blob/master/model/entity/session.go).
- [EmuLinker-K V086ClientHandler, pin 18164cbc](https://github.com/hopskipnfall/EmuLinker-K/blob/18164cbc4c2c0d41455cef8591e5d0e6eba215bc/emulinker/src/main/java/org/emulinker/kaillera/controller/v086/V086ClientHandler.kt).
- [EmuLinker-K FastGameDataCache](https://github.com/hopskipnfall/EmuLinker-K/blob/18164cbc4c2c0d41455cef8591e5d0e6eba215bc/emulinker/src/main/java/org/emulinker/util/FastGameDataCache.kt).
- [Contrato de timeout Socket no Android](https://developer.android.com/reference/java/net/Socket#setSoTimeout(int)).
