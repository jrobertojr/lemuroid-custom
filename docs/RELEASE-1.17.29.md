# VideoGame 1.17.29 — Temas globais e Zyper OS (Claro e Escuro)

- **Novos temas Zyper OS Claro (`zyper_light`) e Zyper OS Escuro (`zyper_dark`)**: inspirados no ZyperOS (R36S), com modo claro real (alabastro `#F5F3EE`, cards brancos, texto escuro e lime `#5B9908`), modo escuro obsidiana (`#090A0D`, cards grafite e lime elétrico `#A3E635`), artes de fundo originais em WebP leve (17,9 KB e 13,0 KB) e layouts dedicados na TV (`ZyperOSTVLayout`) e no celular (`MobileZyperOSPortrait`) com grade de 3 colunas + painel Spotlight e descrição completa rolável.
- **Mudança de tema e layout em todo o sistema**:
  - **Central (`InitialHubScreen`)**: cada um dos 11 temas altera a composição dos cartões (hero widescreen no CineArcade, split Spotlight no Zyper OS e Lado B, lombadas VHS na Locadora, dock flutuante na Sala de Consoles/Vitrine 3D, canais `CH-01..03` na TV de Tubo, neon duplo no Retrô 80/90, rack industrial no Thrash Metal) e o seletor exibe todos os 11 temas com navegação D-Pad simétrica.
  - **Locadora WebView**: injeta `data-layout`, `data-appearance="light|dark"` e todos os tokens de cor/raio do tema ativo em `base.css`/`dashboard.css`, mantendo a grade de 5 colunas na TV, paginação 24/240 e motor de foco espacial.
  - **Multiplayer, Chat e Lobby Kaillera**: adaptados integralmente aos tokens claro/escuro e raios de canto do tema ativo.
  - **Configurações da TV, Preferências por Jogo, Perfis por Sistema e Menu In-Game**: herdam o fundo, superfícies, texto, destaque e foco do tema ativo.
- **Interação de console preservada**: navegação por controle no modo TV, 5 perfis de desempenho, molduras laterais, núcleos, saves, relógio GL nativo e rotação contínua 3D/vinil permanecem intactos.
- **Compatibilidade API 23**: corrigido aviso `NewApi` em `MultiplayerNetplaySession.close()` ao iterar `pendingHostSockets`.

## Validação e limites

223 testes unitários JVM (`:lemuroid-app`), 15/15 suítes JS/Node da Locadora e `lintFreeDynamicDebug` (0 erros) aprovados. Builds `1.17.29-DEBUG` (código 281) gerados para `arm64-v8a` e `armeabi-v7a`.

Não houve teste físico na TV ou celular nesta etapa; validar visualmente os 11 temas nos aparelhos após atualizar.

APKs `1.17.29-DEBUG` / código `281` mantêm o pacote `com.swordfish.lemuroid.debug` e a assinatura debug anterior para atualização direta sem perda de dados.
