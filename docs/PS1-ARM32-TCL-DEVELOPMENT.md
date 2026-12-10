# PS1 ARM32 — Experimental: desenvolvimento e limites

Data: 10/12/2026. Base do app: `5c744c885db64533211331d8c6f482f6fe7b28dd` (1.17.23/código275). Trabalho na branch `codex/ps1-arm32-experimental`; o briefing local preexistente foi preservado. Candidata Android: 1.17.24/código276, mesmo pacote e assinatura debug das atualizações anteriores. Não constitui release pública automaticamente.

## Resultado e escopo

Núcleo adicional **PS1 ARM32 — Experimental**, derivado do SwanStation `631f0fb31b809e0f889d7c551fe695788e39c1d3`, compilado do fonte para Android API23/armeabi-v7a. Não é certificação da TCL/Sony nem versão oficial SwanStation. Não substitui PCSX ReARMed ou os outros quatro núcleos PS1, nem altera escolhas salvas. O suporte geral às quatro ABIs permanece; o candidato existe apenas em processos ARMv7.

No APK ARMv7, selecionar manualmente em Alterar Núcleos → PlayStation ou pelo editor de núcleo/perfil do jogo (X na TV). Os dois acessos usam o mesmo catálogo. No APK ARM64 o rótulo informa que é necessário processo ARM32; não se pode carregar a biblioteca ARMv7 nesse processo. O APK ARMv7 é o candidato destinado à TCL de referência.

Time real desta sessão: agentes `research` (fontes/licenças e revisão independente), `native` (fonte/patch/build/probes) e `integration` (Android, catálogo, compatibilidade, dados e testes), coordenados pelo agente principal (integração final, build/lint, instrumentação e entrega). A propriedade dos arquivos foi separada. A revisão independente identificou e levou à correção do bloqueio de host multiplayer e da inclusão da licença VIXL com grafia `LICENCE`.

[Pesquisa das bases e protocolo TCL](PS1-ARM32-BASE-RESEARCH.md) contém comparação e links primários por commit. O SwanStation selecionado já possui recompilador AArch32, GLES, opções Libretro v0, CHD/PBP e SRAM Libretro. DuckStation legado permanece intocado; o atual standalone não forneceu código para esta derivação. Seu relato de bom desempenho na TCL continua evidência qualitativa do usuário, sem versão/configuração/trecho medidos.

## Intervenções nativas

As alterações são revisáveis em `lemuroid-core-ps1-arm32/patches/swanstation.patch`, com receita, licença e SHA256 no módulo.

- Reconhecer a preferência `RETRO_HW_CONTEXT_OPENGLES3` ao escolher GLES; pedir GLES3.0 primeiro. Corrigir os tamanhos dos arrays de versões, que incluíam entradas0.0 por inicialização parcial.
- Corrigir limpeza das bordas do framebuffer por software: `pitch` é contado em bytes. O código anterior multiplicava novamente pela largura de pixel ao limpar linhas superiores/inferiores, podendo ultrapassar o buffer. Preservar pixels ativos e padding; validar ponteiro, formato, dimensões e pitch recebidos do frontend.
- Proteger acesso ao cartão1 quando não há objeto de memory card, mantendo o contrato SRAM Libretro de128KiB quando carregado.
- Corrigir falha reproduzida em GLES ao receber `context_destroy` após `retro_unload_game`: liberar o display também limpa sua condição de renderer ativo. O teste cobre callback tardio e destruição durante execução com fallback para Software.
- Identidade/versionamento próprios, C++ estático e nomes separados para cache de shaders/cartão compartilhado. O frontend fornece diretório nativo isolado.

Essas são correções de integração e segurança de memória. Não demonstram aceleração do recompilador, ganho sustentado ou superioridade frente ao standalone. O caminho opcional de framebuffer depende de suporte do frontend; não atribuir a correção de bordas a um ganho no LibretroDroid sem comprovar uso desse caminho. Nenhuma alteração especulativa de matemática/temporização/JIT foi mantida para fabricar uma otimização.

## Integração Android e dados

`CoreID.PS1_ARM32_EXPERIMENTAL` foi anexado ao final. Seleção por sistema/jogo funciona pelo catálogo compartilhado TV/celular; processos incompatíveis exibem a indisponibilidade e rejeitam lançamento com motivo explícito, preservando a seleção. A compatibilidade considera a bitness do processo, não apenas as ABIs suportadas pelo aparelho. Não há download silencioso de outro núcleo.

Os cinco perfis permanecem. O novo núcleo usa Recompiler, OpenGL, clock original100%, PGXP desligado,4:3 e widescreen desligado; Equilibrado e os dois rápidos usam1×, Qualidade2× e Qualidade Máxima3×. Os rápidos mantêm parâmetros de emulação iguais ao Equilibrado porque não há baseline que justifique hacks. Resolução maior é aprimoramento visual, sem comprovação de maior fidelidade ou velocidade. Widescreen padrão do DuckStation existente foi preservado.

As opções reais descobertas pelo mecanismo compartilhado são salváveis/restauráveis; escolhas manuais vencem perfis e valem na próxima abertura. Armazenamento `cv_psx_extra_PS1_ARM32_EXPERIMENTAL__<chave>`; as chaves upstream `swanstation_*` permanecem, mas overrides SwanStation antigos não são herdados pelo candidato. Abrir o menu não cria overrides.

SRAM: `saves/ps1_arm32_experimental/<nome>.srm`; cartões nativos recebem esse mesmo diretório separado; cache tem identidade própria. Estados: isolamento pelo novo CoreID e versão de integração1 (formato upstream57, não uma declaração de intercambialidade). Sem importação automática, sobrescrita do progresso original ou compartilhamento de estados entre forks. Multiplayer bloqueado para o candidato antes de lançar sessão, sem anunciar identidade oficial SwanStation. Perfis automáticos, molduras, artes, biblioteca e saves dos núcleos antigos não foram migrados.

## Evidências e validação

Resultados finais: **243 testes JVM** (57 compartilhados e186 do app), zero falhas/erros/skips; **lint zero erros,45 avisos e1informação**. Builds ARMv7/ARM64 aprovados. Após a correção nativa final, o APK ARMv7 foi reempacotado e seu hash interno conferido. Scripts e evidências locais: `tools/validation/ps1-arm32/`, `tools/validation/ps1-arm32-menu/` e `build/ps1-arm32-20261210/`; resumo em `validation-summary.json`. Build do app usa `-PlemuroidAbis=armeabi-v7a` ou `arm64-v8a`.

- ELF32/ARM de4.987.368bytes, dependências Android libc/libm/libdl/liblog, C++estático,113 opções pela APIv0 e init/deinit aprovados no Moto em processo ARM32. API23 é alvo de compilação; não houve aparelho Android23.
-64 cenários do helper de bordas com guardas,16/32bits e padding passaram. A expectativa é independente do helper; não houve benchmark antes/depois de velocidade desse caminho opcional.
- Programa MIPS original, gerado como substituto sintético da BIOS, executou em Software e em EGL/GLES3 reais no Moto. Marcador e contador de RAM avançaram; estado de11.534.336bytes restaurou contador e byte de SRAM de ensaio; SRAM128KiB, reinício e callbacks digital/analógico exercitados.100 quadros por caso,110 quando a destruição ativa do contexto foi seguida por execução Software. O áudio produziu callbacks com amostras zero, esperado para a fixture silenciosa. Não é teste de input físico, protocolo de controle num jogo ou áudio audível.
- Probe GLES independente do coordenador confirmou pedido ES3.0 primeiro e pixels vermelhos em60/60quadros,320×232, no PowerVR B-Series BXM-8-256 do Moto. Não é benchmark, validação Mali ou resolução final da TCL. O pedido `Recompiler` foi conferido como opção e compilação; não houve perfilamento que prove a trajetória efetivamente executada pelo JIT.
- Instrumentação Android passou23 critérios por execução em processos ARM32 e ARM64, usando ActivityTV no Moto: ABI/rótulo, opções, commit, cancelamento/reset, isolamento do Swan, ausência de overrides por leitura e anexação ao PreferenceDataStore. Catálogo usado nesse teste é **sintético**; descoberta do binário é evidência do probe nativo separado. Não afirma teste físico de TV ou visual de todos os menus móveis.
- Moto recebeu ambas as variantes com `adb install -r`, sem limpar dados; ao terminar permanece a ARM64, como antes da sessão. O candidato é explicitamente indisponível nesse processo. Nenhum núcleo/perfil do usuário foi selecionado pelos testes; preferências dos probes ficaram em memória.
- O APK temporário de instrumentação e somente os diretórios de ensaio gerados em `/data/local/tmp` foram removidos ao terminar; os logs e artefatos locais permanecem disponíveis.
- Revisão independente do diff, ELF, licenças, correção do ciclo GLES e arquivo fonte concluída em [relatório próprio](PS1-ARM32-INDEPENDENT-REVIEW.md).

A primeira tentativa de compilar os programas MIPS de teste upstream com o clang do NDK falhou por falta do backend MIPS. Ela não foi contabilizada como aprovação; a fixture final é código original gerado por Python, sem BIOS/ROM/saves do usuário. O crash GLES anterior foi reproduzido antes do fix; após o fix, ambas as ordens de destruição passaram. Isso comprova correção nos cenários de ensaio, sem transformar o resultado em porcentagem de ganho de desempenho.

## Artefatos locais

Todos em `build/ps1-arm32-20261210/`, pacote `com.swordfish.lemuroid.debug`, versão1.17.24-DEBUG/código276, assinatura SHA256 `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`. A última release pública consultada era1.17.23; esta entrega não publicou release.

| Arquivo | Bytes | SHA256 |
| --- | ---: | --- |
| `VideoGame-1.17.24-armeabi-v7a.apk` | 95.848.376 | `f5b107cb915606910e3fa1d0ed7074017b05d5c7ed72ca9d90e0a2047afe475c` |
| `VideoGame-1.17.24-arm64-v8a.apk` | 98.483.473 | `90970106c377bf6f639b63f4157815342d1029257ec84adfa524a9f37df7b48b` |
| `ps1-arm32-corresponding-source-631f0fb.tar.gz` | 8.301.142 | `41d8b88128eba2b9952c7db5c4dbdbc68f8d98a9dfb7caeaa98d6b7a81c676ba` |

Biblioteca final SHA256 `82c37f5d6bc02dbe81367e989d236a69ac5bfda378cae6fd7b47e8689a4280ff`; patch `6ca0a4d0bbe22b68dad3ff2ba33cc58492d6e7752c974b583b5d6aecea161f41`. Manifesto confere artefato e notices. O empacotador verificou assinatura/pacote/versão, ABI única, os quatro cores PSX/N64 existentes e presença/hash do candidato somente no APK ARMv7. ARM64 não contém biblioteca ARM32. x86/x86_64 continuam contemplados pela configuração geral do app, mas não receberam APK ou execução nesta sessão.

Fonte correspondente:1.290 entradas, árvore modificada integral e dependências vendorizadas, patches, receita, licenças e probes com caminhos/dependência de lifecycle preservados, sem pycache. O arquivo foi inspecionado independentemente. A compilação é reproduzível pela receita; não se afirma identidade bit a bit de dois clean builds não comparados.

No Windows, o JDK17 apresentou `Unable to establish loopback connection` em `UnixDomainSockets`. A execução usou `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:/Temp`, apenas no processo de validação, para usar caminho curto; não se alterou configuração persistente do projeto.

## Desempenho: antes/depois e pendências

| Ambiente | Baseline comparável | Candidato | Conclusão permitida |
| --- | --- | --- | --- |
| TCL ARM32/Mali-G57 | Não coletado nesta sessão | Não executado nesta TV | Nenhum ganho de desempenho, fidelidade ou áudio comprovado na TCL |
| Moto G54 | Testes isolados de integração | Probes de carga/menus e ensaio sintético, conforme resultados finais | Não substitui TCL, jogos reais ou driver Mali |

A tentativa de ADB no IP histórico `192.168.15.78:5555` retornou timeout; não houve instalação na TCL, inspeção do APK independente, leitura de suas configurações ou benchmark na TV. O Moto foi identificado como MotoG54 USB antes de qualquer instalação; outros dispositivos não foram alterados.

Ainda necessários: triagem no mesmo jogo/região/trecho/BIOS/resolução, baseline e metas quantitativas fixadas antes de avaliar otimizações; comparação Software/OpenGL/Swan/PCSX/standalone; jogos autorizados2D/3D/framebuffer; uso real de JIT, regularidade/p95, aquecimento/uso de memória e áudio audível; controles físicos, SRAM persistida de ensaio e estado após relançar no app. Ensaios sem limitador e frames entregues ao callback não equivalem à velocidade/fluidez sustentada no aplicativo.

O protocolo detalhado está no relatório de pesquisa. A ausência da TCL não impede entregar fonte, integração e APK experimental; a meta de desempenho na TV permanece aberta.
