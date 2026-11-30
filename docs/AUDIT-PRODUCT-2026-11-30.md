# Revisão geral de produto e confiabilidade — 30/11/2026

## Escopo e conclusão

Revisão estática dos fluxos de Central/configurações, pastas, Locadora, entrada por controle e atualização, complementada pelos resultados da auditoria de 27/11. Não houve alteração de produção, preferências, ROMs ou saves nesta revisão. Não foram consultados servidores externos nem executadas partidas, downloads reais ou testes com controle físico. Os 80 testes JVM e 8 Node aprovados são evidência da integração anterior, não uma nova execução desta revisão.

O app tem uma base funcional, mas ainda não há evidência para homologar toda a experiência como console. As prioridades são previsibilidade de armazenamento, continuidade de downloads, atualização confiável e validação prática dos fluxos completos. Evitar ampliar temas/cores antes de estabilizar esses contratos.

## Achados concretos no código

### 1. Destino de download pode mudar silenciosamente — prioridade alta

`HubConfigManager.resolveWritableConsoleDir`, linha 670, retorna `root.createDirectory(folderName) ?: root`. Se não conseguir criar a subpasta, retorna a raiz como se fosse um destino válido. A Locadora aceita esse resultado para gravação. O arquivo pode ficar fora da organização por console esperada.

Recomendação: falhar com mensagem que identifique a subpasta e permitir corrigir a configuração; mostrar o destino efetivo antes da transferência e após a conclusão. Não usar a raiz como fallback silencioso.

### 2. Download depende da existência da tela — prioridade alta

`LocadoraWebActivity` mantém executor, conexões e cancelamentos na Activity; `onDestroy`, linhas 1028–1034, cancela e desconecta as operações. Sair/destruir essa tela interrompe as transferências. Isso não significa que todo envio do app ao segundo plano destrua a Activity.

Recomendação: transferências persistentes fora da Activity, com mecanismo Android apropriado ao tamanho/duração, notificação, cancelamento e recuperação. A tela deve observar o estado da fila. Continuar preservando arquivos anteriores e publicação por temporário.

### 3. Release mais nova sem APK pode ser anunciada como versão atual — prioridade alta

`GitHubReleaseUpdater`, linhas 119–120, define `isNewer=false` quando não há asset compatível e só marca incompatibilidade se a lista de APKs não estiver vazia. Uma release superior sem APK resulta nos dois indicadores falsos. `InitialHubScreen` então informa que o usuário já está na versão mais recente.

Recomendação: separar os estados "versão nova", "APK ainda não publicado", "arquitetura incompatível", "falha de consulta" e "atualizado".

### 4. Distribuição e seleção de APK frágeis — prioridade média

O build permanece em versionName 1.17.0/versionCode 252. A comparação remota ignora o sufixo após hífen; recompilar a mesma versão não sinaliza atualização. A escolha de arquitetura depende de substrings no nome do asset, incluindo termos amplos como `64bit`. Antes do instalador, a transferência é conferida por tamanho, mas o app não confere metadados de pacote/versão/assinatura do APK. O instalador Android continua sendo responsável por sua validação final.

Recomendação: processo de release com versão/código crescentes, nomes canônicos, assinatura e applicationId compatíveis com a instalação; pré-validação do pacote e mensagens específicas. Debug e release exigem planejamento de migração, não desinstalação automática.

### 5. Pasta global pode ser inferida a partir de registro antigo — prioridade média

`HubConfigManager.getGlobalRomFolderUri`, linhas 339–363, usa preferências Harmony, preferências padrão e, na ausência delas, a primeira URI SAF encontrada na biblioteca. Isso é um fallback observado, não prova de gravação incorreta no aparelho. Pode apresentar como configurada uma pasta apenas inferida, cuja permissão atual precisa ser validada.

Recomendação: distinguir configuração explícita de recuperação sugerida; validar acesso e mostrar "reconectar pasta" quando necessário. Consolidar a fonte de verdade com migração explícita.

### 6. Voltar da Locadora aceita KeyUp cancelado — prioridade média

`LocadoraWebActivity.dispatchKeyEvent`, linhas 944–955, acompanha BACK/B e executa a ação em ACTION_UP sem verificar `event.isCanceled`. O cancelamento de um gesto/tecla pode executar retorno ou fechar a tela. O achado é estático; não foi reproduzido com controle físico.

Recomendação: limpar a marca de tecla pressionada no cancelamento e impedir a ação; padronizar a regra com as demais telas.

### 7. Verificação automática de release fica em cache durante o processo — prioridade baixa

`InitialHubScreen`, linha 172, consulta automaticamente apenas se `cachedRelease` estiver nulo. Depois da primeira resposta, retornar à Central no mesmo processo não atualiza automaticamente a informação. A consulta manual continua disponível.

Recomendação: validade temporal do cache, nova consulta ao retomar após intervalo e tratamento de falha sem ocultar o estado anterior.

## Melhorias de experiência e organização

- Centralizar configurações gerais em uma entrada única: armazenamento, interface/sons, controle, rede/fontes, atualização e diagnóstico. Já há uma entrada de Configurações na Central; não afirmar que ela está ausente. Ajustes por sistema/jogo devem indicar claramente sua precedência e permitir voltar ao valor herdado.
- Definir um contrato de controle entre Central, biblioteca, Locadora e online: A confirma, B volta, foco sempre visível, retorno à seleção anterior e legendas contextuais. Não aprovar apenas porque existe mapeamento de botões no código.
- Separar o estado de catálogo do estado de download e da disponibilidade de jogo online. Listar salas ou alcançar um endpoint não comprova partida compatível.
- Mostrar diagnóstico de fontes: última consulta, autenticação necessária, erro HTTP, tempo limite e catálogo vazio como estados diferentes. Não foi constatada indisponibilidade de fonte nesta revisão.
- Mostrar o ciclo inteiro do download: destino resolvido, progresso, verificação, indexação e "pronto para jogar". Transferência concluída não garante reconhecimento pelo scanner ou compatibilidade com o core.
- Adicionar um diagnóstico exportável com versão, ABI, permissões/pastas, espaço, core e erros recentes, sem credenciais ou dados privados.
- Reduzir gradualmente classes extensas: MultiplayerHubScreen tem 3.637 linhas, MultiplayerNetplaySession 3.038 e MultiplayerRomSyncManager 1.590. Tamanho não prova bug; separar UI, persistência, protocolo e download facilita regressões verificáveis.

## Validação ainda necessária

1. Controle físico: entrar e sair das três áreas, modais, busca, seletor de pasta, configurações e retorno do jogo; sem depender de toque.
2. Download autorizado pequeno: conferir destino exato, conteúdo, indexação e abertura; repetir com cancelamento, falta de permissão, conexão interrompida e arquivo existente.
3. Online entre dois aparelhos: mesma ROM/core, criação/entrada, gameplay, saída e queda de rede. Verificação por protocolo; não extrapolar um teste para todos os servidores.
4. Atualização real: versão superior, assinatura compatível, APK por ABI, preservação de preferências/saves e mensagens dos cenários sem asset/incompatíveis.
5. Áudio e gráficos: sons audíveis, pausa/retorno, lifecycle, foco em todos os temas e perfis, medições no aparelho. A inicialização excepcional de 99,5 s continua sem diagnóstico de execução.

## Ordem sugerida

Primeiro corrigir destino silencioso e estados incorretos da atualização; em seguida desacoplar downloads da tela e consolidar pastas; depois homologar controle/online/atualização em dispositivos. Polimento visual adicional deve partir das falhas reproduzidas, preservando artes aprovadas, perfis, molduras, escolhas de core e saves.
