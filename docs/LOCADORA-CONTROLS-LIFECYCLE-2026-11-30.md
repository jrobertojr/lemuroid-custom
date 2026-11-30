# Locadora: retorno por controle e proteção de downloads — 30/11/2026

## Alterações

- BACK e B somente executam retorno após soltar a mesma tecla pressionada, sem cancelamento do evento. A perda de foco/pausa limpa o estado para não disparar retorno atrasado.
- O retorno do Android, incluindo o caminho do dispatcher para gesto, consulta primeiro o tratamento da página para fechar modais/submenus. Solicitações simultâneas aguardam a resposta JavaScript em andamento.
- Ao fechar a Locadora com transferências registradas, uma confirmação nativa informa que sair cancela os downloads incompletos. A escolha inicialmente focada é **Continuar baixando**. A ação de sair da própria página usa a mesma proteção.
- O registro de downloads e a decisão de fechamento são coordenados; identificadores ativos duplicados são rejeitados. Uma tarefa recusada pelo executor durante destruição devolve cancelamento em vez de lançar uma exceção sem tratamento.
- Permanecem as proteções anteriores de arquivo temporário `.part`, preservação de ROM existente, publicação após conclusão e cancelamento/limpeza de arquivos incompletos.

## Limites

Esta é uma proteção incremental contra saída acidental. **Não foi implementada uma fila persistente**: a Activity ainda possui executor/conexões e os encerra em `onDestroy`. Matar o processo, destruir a Activity ou encerrar o aplicativo pode interromper transferências; a confirmação não é uma garantia de download em segundo plano. Rotação já usa `configChanges` no manifesto, sem recriar normalmente esta Activity.

Uma fila independente exige serviço apropriado, notificação, persistência dos pedidos, coordenação com a autenticação e permissões SAF, recuperação e uma interface que observe o estado sem depender das promises da página anterior. Não afirmar que esse objetivo está concluído.

## Validação

Incluídos três testes JVM puros para cancelamento de KeyUp, correspondência de tecla, consumo único, repetição e limpeza por perda de foco. A execução Gradle é centralizada pelo integrador. Sem teste físico de controle nem download real nesta etapa; a confirmação nativa, o gesto Android e a integração com a WebView ainda precisam de smoke no dispositivo.
