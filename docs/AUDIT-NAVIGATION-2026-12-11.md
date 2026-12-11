# Auditoria de navegação e controles — 11/12/2026

Escopo: Central, Jogar temático (TV e telefone), preferências por jogo/sistema e diálogos de gráficos/desempenho. Inspeção de código após o checkpoint 1.17.27. Não houve instalação, alteração de preferências de dispositivos, download de ROM ou teste físico nesta revisão.

## Falhas corrigidas

1. **Confirmação por soltura órfã em Jogar TV.** A, OK, Enter, B, START, SELECT, X e Y executavam ações em `KeyUp` sem provar que a mesma tela recebera o início da pressão. Uma soltura atrasada após fechar diálogo ou voltar de Activity podia iniciar jogo, abrir opções, favoritar ou navegar. A raiz agora exige código e `downTime` correspondentes; repetições e cancelamentos não armam ações novas.
2. **Mesmo problema em linhas e diálogos da TV.** As confirmações de cards/linhas, seleção de disco, configuração X por disco e voltar dos diálogos compartilham um modificador com pareamento, limpeza ao perder foco e pausa do lifecycle. O modificador mantém callbacks atualizados e não muda clique/toque.
3. **START/MENU e A em Opções no celular não eram pareados.** O tratamento do atalho continua depois dos filhos (`onKeyEvent`), sem interceptar o A de jogos/diálogos. A de Opções continua local ao botão focado. Ambos agora respeitam timestamp/foco/lifecycle.
4. **Central não comparava timestamps.** A Central já tinha um rastreador, mas passava apenas código/cancelamento. Agora passa `downTime` e o limpa imediatamente ao deixar RESUMED, além da limpeza existente nas mudanças de overlay.
5. **B em editores de preferências aceitava soltura sem início.** `GamePreferencesActivity` e `SystemProfilesActivity`, incluindo diálogos, agora exigem pressão pareada. Os editores limpam o rastreador em pausa/perda de foco; fechar um diálogo não deixa B armado no editor.
6. **B de ajuda, opções gráficas, restaurar e sair também era unilateral.** Os listeners nativos em `PerformanceProfileUi`, `CoreOptionsCatalog`, `CoreOptionsPreferenceHelper` e confirmação de saída da TV foram alinhados ao pareamento. Cancelar não altera configurações.
7. **Configurações TV sem fallback explícito para B.** `TVBaseSettingsActivity` agora envia B pareado ao dispatcher de voltar somente quando os Views/Leanback não consumiram a entrada. A pilha interna e os callbacks do submenu Arcade permanecem responsáveis pela navegação.
8. **Jogar vazio podia ficar sem foco após loading.** O efeito de foco executava enquanto a raiz ainda não existia. Quando a primeira biblioteca carregada também tinha tamanho zero, suas chaves podiam permanecer iguais e o efeito não voltava a executar. A conclusão real do carregamento (`libraryReady`) agora participa da chave e da condição do pedido de foco.
9. **Restaurar jogo devolvia foco à Ajuda.** O índice usado após restaurar era 4, mas o botão Restaurar era o índice 5. Corrigido para o próprio botão, sem alterar os valores restaurados.

## Verificação

- `git diff --check`: aprovado no lote da navegação.
- Acrescentadas duas regressões JVM a `BackKeyPressTrackerTest`: soltura de uma pressão anterior não confirma uma nova pressão do mesmo botão; reset de modal/pausa rejeita soltura e repetição até novo Down real.
- Execução Gradle/JVM/lint centralizada pelo agente principal para evitar builds concorrentes. Consultar o relatório geral para o resultado consolidado; este documento não declara esses testes executados isoladamente.
- Revisada a cadeia de foco e a entrega das teclas. Nenhum novo atalho de direção foi introduzido fora da grade de Jogar. L1/R1 continuam trocando filtros; as direções mantêm a lógica espacial/linear existente.

## Preservações e limites

Não foram alterados artes, geometria, temas, chaves persistentes, cinco perfis, seleção de núcleos, emulação, regras de rotação, molduras, identificação da biblioteca ou saves. Os handlers novos não interceptam entrada do jogo.

Inspeção e regressões puras não comprovam comportamento físico de controles, Android TV específico, leitor de tela, teclado virtual ou todos os temas. O caso de biblioteca vazia e as transferências de foco ainda devem ser conferidos com controle físico em uma TV. Não há medição de FPS/jank nem alegação de ganho de desempenho emulado nesta frente.

## Follow-up de integração: armazenamento e WebView API 23

A revisão posterior de `DirectoriesManager` passou a reportar `IOException` quando o armazenamento dos saves não está acessível. Foram adaptados os dois consumidores de interface:

- `GameMenuStatesViewModel`: uma falha de leitura/listagem ou miniatura emite uma entrada explicitamente indisponível e desabilitada, com orientação para verificar o armazenamento e reabrir o menu. Não apresenta slots desconhecidos como vazios e não oferece sobrescrita. Erros que não são de I/O, incluindo cancelamento da coroutine, continuam propagando normalmente.
- `TVGameMenuFragment.initializeLoadAndSave`: Salvar/Carregar ficam desabilitados até a listagem e miniaturas terminarem. Em I/O, as entradas parciais são removidas, as seções permanecem desabilitadas e mostram o motivo. A restrição de carregar para cliente multiplayer e a ausência de suporte a estados são preservadas.
- `LocadoraWebActivity`: acrescentado o callback legado `shouldOverrideUrlLoading(WebView, String)` utilizado em API 23. Ele e o callback por `WebResourceRequest` delegam à mesma guarda: só navegação HTTPS no host local empacotado. Os callbacks de scan/download/ponte e a política de requisições não foram modificados por este follow-up.

`git diff --check` aprovado. Sem Gradle ou instalação nesta frente; a compilação e verificação consolidada permanecem sob responsabilidade do agente principal. Não houve teste de remoção real de armazenamento ou execução em dispositivo API 23 nesta rodada.
