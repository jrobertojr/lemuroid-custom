# Auditoria de preparação, saves e atualização — 11/12/2026

## Escopo e correções

Revisão de leitura de SRAM/estados, diretórios, preparação de partida, entrada externa e instalação de atualizações. O checkpoint público anterior às alterações é a release 1.17.27/código 279.

- Saves e estados passam por `AtomicFile.openRead()`, incluindo recuperação do `.bak` legado. Existência, timestamp e listagem de slots consideram o backup. Erros de leitura deixam de ser interpretados como save ausente; a abertura da partida falha de modo controlado, evitando continuar com SRAM vazia e sobrescrever dados que não puderam ser lidos. Apenas ausência ou arquivo vazio permite o caminho de importação anterior. Nenhuma chave de save foi migrada ou apagada.
- Diretórios externos indisponíveis passam a produzir IOException explícita. `File(null, "saves")` podia construir um caminho relativo e aparentar sucesso em outro local. Criação e natureza de diretório são verificadas, sem mudar as pastas configuradas. Menus móvel/TV mostram indisponibilidade em vez de inventar slots vazios.
- O loader prepara saves/opções/diretórios antes de abrir descritores virtuais da ROM e fecha descritores pendentes se a preparação ou entrega falhar. Cancelamento é propagado, sem conversão em erro genérico. A entrega pelo Flow ainda possui as condições de ownership da arquitetura existente; não se afirma ausência universal de vazamentos.
- A Activity pública de abertura externa valida esquema, host, caminho e ID positivo. URI ausente, incompleta, overflow e números inválidos deixam de alcançar indexação/`!!`/`toInt()` sem tratamento.
- O atualizador rejeita downloads simultâneos no processo; o download ativo mantém seu ownership e a trava é liberada inclusive em falha/cancelamento. APKs recentes são conservados por 24 horas para que o instalador assíncrono possa continuar lendo sua URI. A coleta remove somente temporários/APKs antigos, preservando arquivos de outro tipo e timestamps futuros.
- Atualizações usam nome UUID, arquivo `.part`, limite de 1 GiB e reserva de 4 MiB. Tamanho informado e bytes recebidos são limitados; tamanho final positivo é obrigatório. Pacote, versão, assinatura e ABI continuam verificados antes de publicar o arquivo por rename e entregá-lo ao instalador. Falha limpa somente o temporário da operação. Isso não substitui as verificações do instalador Android nem promete espaço suficiente se outro aplicativo consumir armazenamento simultaneamente.

## Evidência e limites

Testes JVM novos exercitam escolha do backup, propagação de falha de leitura, ausência/vazio, diretório externo nulo/inválido, parser de URI, exclusão concorrente de download, recuperação da trava e limites/retenção. Os testes de política de arquivo são JVM com arquivos temporários e leitores injetados; não simulam um provider SAF real nem uma queda de energia no Android. Resultados integrados constam no relatório geral.

A semântica de recuperação e a disponibilidade desde API 17 foram conferidas na [documentação oficial de AtomicFile](https://developer.android.com/reference/android/util/AtomicFile.html). AtomicFile não fornece exclusão mútua por si só; o bloqueio de processo de jogo existente foi preservado. Não houve instalação, atualização de dados do usuário, abertura de ROM ou exclusão de arquivo real nesta auditoria. A revisão independente encontrou uma regressão intermediária de encoding nas mensagens do atualizador; ela foi retirada antes da compilação final.

A revisão complementar de encerramento/captura de partida está em `AUDIT-RUNTIME-AUDIO-REVIEW-2026-12-11.md`. Não atribuir ganhos de FPS ou áudio a estas correções de integridade e recursos.
