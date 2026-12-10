# Pasta global e identidade dos carregamentos — 10/12/2026

## Problemas confirmados

- `PixelLoadingScreen`, o splash HTML da Locadora e o drawable de abertura externa de jogos ainda referenciavam a marca anterior.
- O seletor nativo gravava `external_folder` nas preferências legadas, enquanto a Central/Locadora podiam priorizar uma cópia Harmony antiga. O scanner também lia a cópia legada.
- A seleção global feita dentro da Locadora ficava no estado Web e não era gravada como seleção global nativa.
- Selecionar novamente a mesma URI não renovava a permissão no seletor nativo. A limpeza antiga podia revogar concessões de outras pastas antes de confirmar a nova.

## Correções

`RomFolderPreferences` centraliza a URI no armazenamento Harmony multiprocesso. Uma migração identificada traz a última escolha dos seletores nativos antigos, priorizando o legado apenas na primeira leitura; depois, o legado nunca substitui a seleção canônica. Leituras não inferem um padrão a partir da biblioteca. Reiniciar todas as configurações mantém o marcador de migração para não ressuscitar uma seleção legada em outro processo.

O scanner SAF, a Central, os consumidores de `HubConfigManager` e o resumo móvel usam essa fonte. O resumo da Central é atualizado ao retomar a Activity. Novas seleções usam commit confirmado antes de agendar a indexação, incluindo o seletor global da Locadora (`games`); escolhas por console permanecem separadas. O resultado pendente da Locadora é conservado na recriação da Activity. Consultas ao provedor e gravações do seletor rodam em IO.

O seletor conserva as permissões efetivamente concedidas pelo Android, exige leitura persistida, renova a mesma URI e não revoga concessões alheias. Cancelar não altera a escolha. Falhas de armazenamento/permissão não apagam a URI, a biblioteca ou os saves. O seletor legado de TV não grava mais a string `null` quando recebe resultado sem caminho.

`RomFolderGate` verifica diretório legível e concessão persistida antes dos três módulos da Central: Jogar, Locadora e Multiplayer. Também verifica a abertura direta/restaurada da Locadora e a retomada de seções móveis/TV. Configurações e Central continuam acessíveis para permitir a correção. O aviso oferece **Configurar pasta**, abrindo diretamente o seletor, ou **Voltar à Central**. Repetições não duplicam o aviso. B exige Down/Up correspondentes e fecha o aviso; seu ciclo de vida elimina o diálogo ao destruir a Activity. A verificação de leitura não equivale a permissão de escrita para downloads, que continua sendo verificada pelo fluxo próprio.

A marca atual é uma cópia binária do portal pixelart aprovado, reutilizada no carregamento Compose e no drawable nativo. As três referências HTML antigas foram substituídas pelo portal Web existente. Nenhuma imagem nova foi gerada. Fundos, splash principal, temas e ícone Android foram preservados. A análise estática sinaliza a duplicação intencional desse PNG com o launcher.

## Validação

- Build ARM64 FreeDynamicDebug aprovado, com o código-base experimental PS1 já existente preservado.
- 251 testes JVM: 186 app + 65 shared, zero falhas/erros. Oito testes novos cobrem migração, recriação, proteção contra legado obsoleto, ausência/reset, repetição e falhas de gravação/migração.
- 16 verificações JS aprovadas: bootstrap nativo, armazenamento e corridas de sincronização da biblioteca.
- Lint: zero erros, 48 avisos e três informações. Em relação à base: duas sugestões de `apply()` no reset (commit é intencional antes do rescan), um PNG duplicado intencionalmente e duas informações sobre boxing dos contadores de retomada. Demais avisos preexistentes.
- Moto G54 atualizado com `install -r`, preservando dados. Probe nativo final: 27 critérios aprovados, incluindo as três entradas reais, cancelamento, B com tempos de Down/Up correspondentes, provedor inválido, pasta real legível, renovação da concessão, preservação de todos os modos READ/WRITE, seletor Android e igualdade dos pixels das marcas nativa/Web.
- O probe usa preferências canônicas em memória e restaura a referência original. Não seleciona uma nova pasta real nem baixa/exclui ROMs. A concessão real preexistente foi exercitada (`realReadableGrantTested=true`). Pacote temporário de teste removido ao concluir.
- Build ARMv7 aprovado. APKs limitados à ABI correspondente, ARM64/ARMv7, com pacote e assinatura de atualização preservados. Hash do APK instalado no Moto confere com o artefato ARM64 final.

Evidências locais em `build/rom-folder-20261210`, incluindo resultado nativo, APK ARM64 e probe reproduzível em `tools/validation/rom-folder`.

## Limites e continuidade

Sem teste físico na TCL, controle físico, gameplay ou download de ROM. Teclas virtuais/Activity TV no telefone não equivalem à navegação real na TV. O probe em memória não é prova de uma sessão de gravação real entre processos; a persistência é sustentada pela fonte Harmony única, commits, revisão dos leitores/escritores e testes da política.

As regras de emulação/perfis, molduras, escolhas de núcleos, saves e artes aprovadas não foram alteradas. A integração experimental PS1 dos commits anteriores foi preservada. Não foi publicada release nesta tarefa. A candidata local mantém 1.17.24/código276 do trabalho experimental; uma próxima release pública deve aumentar versão/código para alcançar equipamentos que já receberam 276.
