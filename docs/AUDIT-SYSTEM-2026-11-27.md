# Auditoria e polimento do sistema — 27/11/2026

## Resultado e escopo

Auditoria com cinco agentes ao longo do trabalho, respeitando o limite de quatro simultâneos, com duas rodadas por área e revisão cruzada. Foram examinados interface móvel/TV e Central, temas, renderizadores, controles, biblioteca, scanner, cache, configurações por jogo/sistema, salvamento, áudio de interface, downloads/atualizador e partes de multiplayer. As correções são incrementais sobre o projeto existente.

O repositório iniciou sem alterações locais indicadas por `git status --short`, no commit `f46ffb6`. Não houve reset, checkout ou limpeza de arquivos do usuário. Nenhuma preferência ou save da TV foi alterado. Não houve instalação, publicação, download de ROMs ou atualização de dependências/cores.

Esta auditoria de código e verificações automatizadas não equivale a jogar todos os sistemas/ROMs, ouvir todas as saídas de áudio ou validar visualmente todos os aparelhos. As limitações de execução estão explicitadas abaixo.

## Correções por área

| Área | Problemas corrigidos | Evidência detalhada |
| --- | --- | --- |
| Biblioteca | Limpeza após varredura interrompida; armazenamento inacessível tratado como vazio; falhas sinalizadas como sucesso | [Biblioteca e preferências](AUDIT-LIBRARY-2026-11-27.md) |
| Scanner e organização | Leituras parciais/EOF, dependência de `available()`, seriais incompletos, CUE/M3U inválidos ocultando discos, BOM/comentários/caixa | [Biblioteca e preferências](AUDIT-LIBRARY-2026-11-27.md) |
| Cache e retorno | ROMs de mesmo nome reutilizando conteúdo errado; caminhos fora da pasta do jogo; limpeza incompleta/falha ao esgotar candidatos; extras ausentes no retorno | [Biblioteca e preferências](AUDIT-LIBRARY-2026-11-27.md) |
| Gráficos | Capa perdida após recriação EGL; atualização de perfil em limpeza de preferências | [Interface e gráficos](AUDIT-UI-2026-11-27.md) |
| Navegação e layout | Analógicos bloqueando um ao outro; passos rápidos perdidos; KeyUp cancelado executando ações; seleção fora da área visível; seletor de tema excedendo espaço; seleção de sala mudando após ping | [Interface e gráficos](AUDIT-UI-2026-11-27.md) |
| Saves | Descriptor fechado antes de sincronização; falhas descartadas; carregamento preso; mensagens falsas de sucesso; estado vazio; cancelamento repetindo I/O | [Runtime e áudio](AUDIT-RUNTIME-2026-11-27.md) |
| Áudio | Erros e escritas parciais de AudioTrack ignorados, deixando eventos seguintes sem recuperação | [Runtime e áudio](AUDIT-RUNTIME-2026-11-27.md) |
| Multiplayer | Estado zlib incompleto ou com tamanho divergente enviado à desserialização nativa; desconexão bloqueada impedindo fechar os demais sockets | [Runtime e áudio](AUDIT-RUNTIME-2026-11-27.md) |
| Rede/Locadora | Limite de payload conferido só depois de alocar corpo inteiro; cache compartilhado entre autenticações/cabeçalhos e GET/HEAD; URL inválida sem resposta estruturada | Seção abaixo |
| Downloads | Arquivo local apagado antes de terminar transferência; arquivo parcial indexável; truncamento anunciado como conclusão; cancelamento do atualizador engolido | Seção abaixo |

## Rede e downloads

`BoundedInput.readBoundedBytes` limita a leitura enquanto os bytes chegam, incluindo corpos sem Content-Length e descompactação transparente do cliente. São aceitos limite exato, EOF e leituras curtas/zero; ultrapassar o limite lança erro antes de armazenar o restante. A ponte HTTP usa teto de 8 MiB nas respostas de catálogo/metadados/XML/erros e também na leitura de cache. O JSON de releases tem teto de 2 MiB. Isso limita os corpos de resposta; não representa um orçamento total de heap ou prevenção de todo OOM possível.

O cache HTTP diferencia URL e cabeçalhos efetivos, incluindo autenticação, por hash. HEAD não devolve o corpo de um GET em cache. Tokens não são escritos nas chaves/metadados do cache. Os corpos autenticados continuam em cache privado do aplicativo, como antes; não houve migração de credenciais ou alteração da configuração das fontes.

Download SAF usa nome temporário aleatório terminado em `.part`, verifica que recebeu conteúdo e, quando informado, tamanho completo. Só então renomeia para a ROM final. Falha/cancelamento remove apenas o temporário criado pela operação. A publicação é protegida contra duas transferências simultâneas do mesmo nome dentro desta Activity. Operações posteriores não apagam o arquivo já concluído.

Arquivo de destino existente é preservado e a interface recebe mensagem explícita de colisão; esta etapa não implementa substituição de ROMs. Não é garantida atomicidade de rename em todo provedor SAF, nem coordenação com gravação por aplicativos externos. Integridade por tamanho não substitui hash conhecido do conteúdo.

O atualizador valida transferência não vazia e tamanho informado antes de abrir o instalador, verifica cancelamento dentro do loop e propaga CancellationException. Não foi disparada instalação real. As regras existentes de seleção de APK por ABI foram preservadas.

## Validação integrada

**Execução final aprovada: `BUILD SUCCESSFUL`, 6 min 7 s, 445 tarefas (53 executadas e 392 atualizadas).** A variante verificada foi FreeDynamicDebug, com APK ARMv7. Não houve alterações de produção depois dessa execução.

| Verificação | Resultado |
| --- | --- |
| Testes JVM compartilhados | 33 aprovados, 0 falhas/erros/ignorados |
| Testes JVM do aplicativo | 47 aprovados, 0 falhas/erros/ignorados |
| Total JVM | **80 aprovados**, incluindo 31 testes novos |
| Suíte JavaScript da Locadora | **8 aprovados** |
| Lint integrado | **0 erros, 45 avisos, 1 informação**; avisos triados abaixo |
| Build APK ARMv7 | Aprovado |
| ZIP do APK | CRCs íntegros, 27 bibliotecas nativas, somente armeabi-v7a |
| Assinatura APK | apksigner exit 0; v1 e v2 verificadas |

APK: [lemuroid-app-free-dynamic-debug.apk](../lemuroid-app/build/outputs/apk/freeDynamic/debug/lemuroid-app-free-dynamic-debug.apk), **86.095.312 bytes (86,1 MB)**. SHA256: `ad5a7374bbdcd435bde34baacdff90e376af6e567381bf6d2017ff4727b526eb`.

Evidências locais: [log final](../build/audit-2026-11-27/integration-final.log), [resumo JSON](../build/audit-2026-11-27/validation-summary.json), [lint HTML](../lemuroid-app/build/reports/lint-results-freeDynamicDebug.html), [testes do app](../lemuroid-app/build/reports/tests/testFreeDynamicDebugUnitTest/index.html), [testes compartilhados](../retrograde-app-shared/build/reports/tests/testDebugUnitTest/index.html). Logs e binários estão em diretórios de build ignorados pelo Git; relatórios e fontes/testes estão no working tree.

A [revisão independente final](AUDIT-REVIEW-2026-11-27.md) encontrou uma regressão da primeira correção: falha de captura do autosave descartava a SRAM já capturada. Foi corrigida antes de concluir a validação: o snapshot transporta essa falha separadamente; a escrita persiste primeiro a SRAM e só depois propaga o erro de autosave, preservando estado anterior e aviso ao usuário. Não foi identificado outro bloqueador concreto nessa leitura, o que não prova ausência de bugs.

Verificações já executadas:

- Suíte Node da Locadora: **8 testes aprovados**.
- Sintaxe dos **13 arquivos JavaScript** da Locadora: sem erro.
- Parsing dos **283 XMLs** de `*/src/main`: sem erro sintático. Isso não equivale a validar todas as referências e traduções; o build/lint complementa esta checagem.
- Validador de arte: **48 L3D2, 10.868 triângulos e 24 miniaturas** aprovados em SHA256, limites, normais, UV e dimensões.
- Revisão cruzada e `git diff --check`: sem erro de whitespace na revisão.

Novos testes: 6 scanner, 2 parser CUE/M3U, 4 cache, 4 descompressão netplay, 3 encerramento com prazo, 1 retenção de pulso Kaillera, 5 leitura limitada, 3 tamanho HTTP compatível e 3 Base64/CAS (**31 testes novos**). Os testes novos e os existentes são executados pelo Gradle centralizado.

A primeira integração completa encontrou um teste adicionado após o snapshot das fontes principais, sem o helper na compilação já iniciada. A execução foi repetida com as fontes finalizadas. A segunda integração compilou e gerou APK, mas revelou dois testes antigos de rede desalinhados com o runtime existente: o teste UDP Kaillera não simulava frames para liberar o latch de botões; o teste RetroArch ignorava o reset inicial da sincronização lockstep. Os testes agora simulam os frames e aguardam a sincronização inicial antes de exigir um callback adicional de reset. Asserts e timeouts foram preservados; não se alterou produção para acomodar os testes. Foi adicionado um caso que comprova DOWN/UP entre frames e ausência de release duplicado.

O lint integrado revelou **25 erros**: chamadas sem compatibilidade com API 23 (`contentLengthLong`, `updateAndGet`, `computeIfAbsent`, `newKeySet`, `HashMap.putIfAbsent`, Base64 Java), despacho de teclas por uma API restrita e dois placeholders de tradução ausentes. Foram corrigidos sem elevar minSdk, adicionar dependências, desativar verificações ou criar baseline que esconda os erros. O tamanho HTTP é lido como Long pelo helper comum; CAS usa get/compareAndSet; conjuntos de aliases preservam a inserção concorrente; Base64 usa Okio já presente. Locadora passou a AppCompatActivity, com tema compatível e despacho público. Os textos turco/húngaro receberam seus argumentos de formato.

Comandos usados na validação:

```powershell
$env:JAVA_TOOL_OPTIONS='-Djdk.net.unixdomain.tmpdir=C:/Temp/lemuroid-audit-java'
.\gradlew.bat --no-daemon --no-configuration-cache --continue :lemuroid-app:testFreeDynamicDebugUnitTest :retrograde-app-shared:testDebugUnitTest :lemuroid-app:lintFreeDynamicDebug :lemuroid-app:assembleFreeDynamicDebug -PlemuroidAbis=armeabi-v7a
node --test tools/validation/locadora-repos/test_locadora_repos.mjs
python tools/art/validate_l3d.py
git diff --check
```

O diretório temporário Java foi criado antes da execução. Essa configuração foi aplicada apenas aos processos desta sessão: o primeiro build falhou na criação de comunicação local Java (`PipeImpl/UnixDomainSockets`, `Invalid argument: connect`). Depois, entradas de cache `transforms` sem metadados legíveis impediram configurar o Gradle. O cache de transforms 8.10.2 foi movido para `C:/Temp/lemuroid-audit-java/transforms-backup` para regeneração; a primeira entrada isolada está no mesmo diretório, como `corrupt-transform-c89a081a1573f3d1e61b09bd4278f816`. Não foram apagados fontes nem dependências baixadas, nem alteradas configurações globais de Java/Gradle.

## Ambiente e limites de execução

### Triagem dos avisos de lint

Os avisos remanescentes não foram ocultados. `ApplySharedPref` pede trocar commit por apply, mas confirmações antes de worker/lançamento fazem parte do contrato de persistência deste projeto; não se aplicou essa sugestão mecanicamente. `Recycle` em LanDiscoveryHelper é um falso positivo de transferência de propriedade: o stream retornado pela lambda entra em `use` nos dois caminhos VGR1/HTTP, incluindo escrita de cabeçalhos e falhas; o socket fecha em finally. `InlinedApi` passa a constante de serviço para ServiceCompat, que faz a compatibilidade por versão.

Outros avisos indicam dívida de manutenção ou revisão específica: parâmetros Modifier, anotações de nullability redundantes, capitalize com locale implícito, fragmentos XML legados, descrições acessíveis de ícones, margens em telas RTL, ícone monocromático/formato de launcher, possível overdraw, strings concatenadas e APIs/configuração de armazenamento antigas. Mudanças de ícones/artes aprovadas, migração de navegação, revisão ampla de idiomas, distribuição a TVs somente Ethernet e alterações de permissões exigem validar seus fluxos e não foram introduzidas para zerar contadores. Não houve supressão nova nem alegação de acessibilidade/RTL integralmente auditados em execução.

- ADB não encontrou dispositivo conectado. `adb connect 192.168.15.78:5555` terminou por timeout. A máquina reportou rede Ethernet `10.215.10.215`, sem endereço Wi-Fi da rede histórica. Não se deduz que a TV esteja desligada; apenas que o endereço registrado não esteve acessível nesta sessão. Foi solicitado ao usuário um endereço atualizado.
- Não houve reprodução de som audível, medição de latência, teste HDMI/Bluetooth, controle físico, screenshots de TV, gameplay ou medição de FPS nesta auditoria.
- A inicialização excepcional de 99,5 s registrada no histórico não foi reproduzida nesta sessão. Continua exigindo trace/logcat de inicialização na TV; esta auditoria não atribui correção ou tempo típico de abertura a ela.
- Não houve injeção de falha real de armazenamento cheio/USB removido nem teste do provedor SAF da TV. Cancelamento/limites/recuperação foram analisados pelo código e testes que não exigem dispositivo.
- Os cores nativos existentes e LibretroDroid não receberam uma revisão linha a linha de todos os upstreams. A compilação e os contratos de integração não comprovam compatibilidade de todos os jogos.
- Os três perfis, critérios automáticos, precedências jogo/sistema/geral, isolamento de estados e SRAM, escolhas de cores, molduras e chaves dos temas foram preservados. Nenhuma arte foi alterada; portanto não houve geração nem pesquisa de novas artes. A rotação dos objetos nos três perfis e o clock GL nativo permanecem.
- Cache de ROM passou a identificar a origem pela URI. Conteúdo antigo sem origem verificável não é reutilizado; a próxima abertura pode recopiá-lo e ocupar espaço temporariamente até limpeza do cache gerido. Saves não foram movidos.
- Encerramento netplay recebeu watchdog daemon independente dos locks de escrita: ao vencer 300 ms, fecha todos os sockets capturados. O caminho normal continua enviando disconnect e libera o watchdog imediatamente por latch. Foram preparados testes JVM com sender bloqueado por latch, sockets reais, exceção intermediária de fechamento, sucesso e erro de envio. A JVM pode atrasar o agendamento; 300 ms é o prazo solicitado, não uma garantia de tempo real. Um monitor externo permanentemente retido ainda pode reter o sender daemon, mas deixa de manter os sockets abertos. Nenhum peer físico ou rede congestionada foi usado nesta validação.
- Avisos de APIs Gradle obsoletas, versão testada do plugin Baseline Profile e warnings C/C++ upstream não representam por si só sintomas reproduzidos. Não foram feitas atualizações amplas ou refatorações de dependências apenas para eliminar avisos.

## Reversão e continuidade

As alterações estão no working tree para revisão; nenhum commit foi criado. Podem ser revertidas por hunks após revisão do diff, preservando trabalho posterior. Não execute reset geral. Os relatórios de área identificam os arquivos e o comportamento anterior.

Antes de declarar concluída a validação em TV: instalar o APK ARMv7 sem limpar dados; confirmar preferências atuais; testar biblioteca/retorno, remoção temporária de acesso ao USB, sons de navegação, áudio de partida/pausa/retorno, ambos os analógicos, menus em todos os temas, perda/recriação de EGL, saves e falha de download. Em multiplayer, usar dois aparelhos e testar desconexão/latência/compatibilidade de core e ROM. Restaurar qualquer seleção temporária e registrar o que realmente foi observado.
