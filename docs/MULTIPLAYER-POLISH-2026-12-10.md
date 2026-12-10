# Correções Multiplayer e densidade — 10/12/2026

Implementação autorizada após `AUDIT-MULTIPLAYER-2026-12-10.md`. A autorização posterior do usuário proíbe instalação: nenhum build desta entrega foi instalado. O trabalho N64 de outra sessão foi preservado no workspace e excluído desta release mediante checkout separado.

## Correções por diagnóstico

- MP-01: porta direta validada de 1 a 65535, mesma resolução para hospedar/conectar. Listener usa exatamente a porta escolhida; bind ocupado informa falha explícita em vez de trocar silenciosamente.
- MP-02: foco real determina a ação no lobby. Confirmação e atalhos exigem Down/Up correspondentes e não repetem envio ao segurar A. Campos mantêm seu tratamento próprio.
- MP-03: Hub cancela consultas ao parar e retoma ao iniciar, com geração/contexto para descartar resposta antiga. Preserva seleção por ID e vizinho quando removida.
- MP-04: lobby fecha a sessão ao ir para segundo plano e exige reconexão explícita ao retornar. Guarda handoff pelo lifecycle; não restaura sockets terminais.
- MP-05: após 45 segundos sem mensagem válida, sinaliza conexão sem confirmação e oferece reconectar. Silêncio não é prova de queda e não provoca desconexão automática nem mensagem inventada de protocolo.
- MP-06: selecionar rede em Criar mantém a aba e recalcula o contexto.
- MP-07: removida tentativa de forçar entrada quando há incompatibilidade comprovada de ROM, eliminando também o caminho que descartava senha. Senha não é persistida.
- MP-08: detalhes abrem em diálogo com alvo próprio e rolagem pelo direcional.
- MP-09: histórico segue último ID quando o usuário está no fim, preserva leitura manual; frases têm estado/rolagem ligados à seleção e foco.
- MP-10: paisagem estreita continua com interface móvel; estado leve de filtros, busca, aba e criação é salvável. Toolbar móvel usa Ações para evitar quatro botões comprimidos.
- MP-11: menu Ações completo, inclusive busca, filtros, ordem, atualização, detalhes e chat. Segurar OK abre o menu no remoto simples; atalhos de gamepad preservados.
- MP-12: selo de suporte passa a indicar necessidade de verificação, sem alegar compatibilidade de partida apenas por sistema.

Formulários usam confirmação pareada com timestamp; porta inválida tem erro visível e bloqueia salvar. Erros acionáveis permanecem até dispensar, avisos normais duram oito segundos. Ping é descrito como estimativa de acesso, sem equivalência com RTT/estabilidade da partida.

## Botões e espaço

Modo TV usa ações de aproximadamente 30–32 dp, com espaçamentos, cartões e painéis menores. Fechar/Cancelar nos diálogos compartilhados vira indicativo B Voltar; chat não apresenta botão Fechar na TV. Botões móveis mantêm área mínima de 48 dp. Contexto de estilo usa CompositionLocal separado, sem alterar emulação ou os temas aprovados.

## Validação e limites

Testes JVM cobrem resolução/validação de porta, seleção, prazo de confirmação, pareamento de teclas e socket real ocupado em loopback. Probes Android foram preparados e compilados para lobby/Hub/chat, porém não executados após a instrução de não instalar. Não declarar teste Compose nativo, controle físico, teclado virtual, gameplay entre aparelhos, áudio audível ou estabilidade prolongada.

A revisão independente encontrou e orientou correções adicionais de ordem do observador de foco, início de sessão dependente de foreground, falha de bind e excesso de botões móveis. Resultado final de JVM, builds e lint está em `RELEASE-1.17.26.md`.

Não se promete rede infalível. NAT, Wi-Fi, servidor remoto, versões e opções dos cores continuam relevantes. Preferências de core/perfil/moldura, namespace de saves, pasta global e artes existentes permanecem preservados.
