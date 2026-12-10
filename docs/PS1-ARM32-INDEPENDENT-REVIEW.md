# Revisão independente — PS1 ARM32 experimental

Data: 10/12/2026. Revisor: agente de pesquisa/revisão, separado dos agentes nativo e de integração. Revisão de código somente; não editaram-se os arquivos Kotlin/nativos nesta revisão.

## Estado desta revisão

Primeira passagem sobre o diff em desenvolvimento. Build nativo, manifesto, receita definitiva e resultados dos probes ainda estavam sendo produzidos; portanto os itens abaixo não equivalem a aprovação final nem a teste na TCL. O relatório será atualizado após estabilização.

## Achado corrigido

**Multiplayer:** excluir o candidato de `resolveCoreForRoom` e retornar `supportsNetplaySavestateSync=false` não impedia um host de lançar o candidato: `GameLauncher` continuava anexando sessão com sincronização desativada. Achado enviado ao agente de integração e coordenador. Foi acrescentado um bloqueio explícito `experimental && stagedMp != null` antes de updater/launch, com mensagem e limpeza da sessão pendente. Diff revisado: a correção impede a entrada por esse ponto sem trocar o núcleo ou iniciar uma sessão parcialmente compatível.

## Contratos conferidos na primeira passagem

- CoreID acrescentado ao fim; catálogo PS1 conserva PCSX ReARMed e cinco opções anteriores, sem mudar o padrão.
- `CoreCompatibility` cruza arquiteturas do core com ABIs da **bitness do processo**, usando APIs disponíveis desde API23; evita aceitar ARM32 só porque o aparelho ARM64 também anuncia suporte a32bits.
- O catálogo permite identificar a opção como indisponível nos outros processos; `GameLoader` rejeita antes da carga da biblioteca. `GameLauncher` também recebe gate antecipado com mensagem sem modificar a escolha.
- Configuração do candidato usa controles digital1/DualShock261, opções reais `swanstation_*`, JIT e OpenGL explícitos. Perfis nativos1x em Equilibrado/rápidos,2xQualidade/3xMáxima; não mudam clocks emulados, molduras ou defaults dos núcleos anteriores.
- Merge existente põe escolhas manuais após perfil; namespace adicional usa novo CoreID. Leitura de opções legadas compartilhadas está explicitamente desligada para o candidato, evitando herdar overrides do Swan existente.
- SRAM do candidato tem diretório próprio por CoreID; leitura, escrita e coerência de datas usam o mesmo namespace. O migrador disponível só atende melonDS, portanto não importa SRAM de outro PS1 implicitamente. Demais núcleos conservam o caminho anterior.
- `GLRetroViewData.savesDirectory` aponta para diretório próprio do candidato. Patch nativo separa nome do cartão compartilhado e cache de shaders; cartão primeiro mantém Libretro SRAM. Estado frontend continua usando novo CoreID/`statesVersion=1`; formato interno upstream57/min42 não implica interoperabilidade entre forks.
- UI/reset reaproveitam mecanismo compartilhado; probe usa catálogo simulado e preferências em memória. Esse probe valida controles de menu/persistência lógica/hierarquia TV, mas não descobre opções do binário nem comprova gameplay/GLES. Isso deve ser coberto pelo probe nativo separadamente.

## Revisão nativa inicial

Patch GLES reconhece `OPENGLES3`, pede3.0 antes de3.1/3.2 e corrige tamanho dos arrays, removendo entradas zeradas involuntárias. Alteração funcional de negociação, sem ganho deFPS demonstrado.

Novo helper de bordas usa `pitch` como bytes, corrigindo multiplicação indevida por pixel_size no caminho opcional de framebuffer do frontend. O patch valida dados/formato/dimensões/pitch e preserva o retângulo ativo/padding. A matemática do ponteiro de saída já usa `top*pitch + left*pixel_size` no upstream. Necessário conferir testes com guardas e formatos16/32bits, além dos cenários de software que de fato obtêm esse framebuffer. A correção de segurança não deve ser descrita como ganho de velocidade na TCL.

Callback SRAM passa a validar cartão nulo antes de dereferenciar. Inicialização sem conteúdo e callbacks não substituem roundtrip de SRAM/estado durante execução.

## Pendências para fechamento

1. Receita/pin de fonte e dependências, licenças correspondentes, manifesto SHA256, ELF/dependências, exclusividade ARMv7.
2. Resultados reais dos testes e probes, destacando quais inicializam e quais executam conteúdo autorizado.
3. Conferir aviso de estado experimental/menu fora de partida, opções/reset e gate multiplayer em regressões.
4. Sem TCL disponível, qualquer desempenho/Mali/temperatura sustentada permanece pendente. Sem conteúdo apropriado no teste, áudio audível, controles físicos e saves de gameplay também devem permanecer declarados como não validados.

## Segunda passagem — integração e artefato produzidos

A integração recebeu regressões JVM de catálogo/default/ordinais, filtro ABI, perfis/precedência manual, isolamento de overrides e IDs digital/analógico. Foram conferidas as chamadas de leitura/escrita de SRAM e coerência de autosave, o gate de bitness no launcher e no loader, e o bloqueio explícito de multiplayer. Não se identificou outro defeito bloqueante nesses caminhos na revisão estática. Resultado de execução Gradle ainda depende dos logs da coordenação.

Foi executado independentemente `python lemuroid-core-ps1-arm32/tools/build_core.py --verify`: **PASS** para o artefato disponível, patch e avisos listados. `llvm-readelf -d` confirmou dependências dinâmicas somente `liblog.so`, `libdl.so`, `libm.so` e `libc.so`; não há dependência de `libc++_shared.so` ausente. ELF32 ARM é confirmado pelo verificador; API23 é o alvo da receita, não teste físico num Android23.

Artefato examinado: 4.987.368 bytes, SHA256 `dba23591193b13651327d5c6419e63d1f4eff356f3899bf3b92ae1cd971692f6`. Patch examinado: SHA256 `f46da4480bd26f733879390f9908ab86c758556a6f343efad8e4604b961ce81a`. Esses hashes identificam a versão revisada, não certificam todas as combinações de jogos/driver.

**Achado de empacotamento enviado ao nativo:** o coletor aceitava `LICENSE` e não `LICENCE`, omitindo `dep/vixl/LICENCE` (BSD) dos avisos do APK. `AUTHORS` não substitui condições/disclaimer. Solicitada inclusão da grafia britânica e atualização do manifesto/avisos. Fonte integral arquivado preserva o texto, mas o pacote de notices também deve incluí-lo.

A receita confere commit e recusa diferenças desconhecidas no cache existente; o fonte selecionado não possui `.gitmodules`, e as dependências são incluídas no próprio checkout. O arquivo fonte correspondente deve conter árvore completa modificada, dependências, patches e receita. A revisão de reprodução não pressupõe identidade bit a bit de dois rebuilds sem verificação adicional.

O teste de bordas cobre 64 combinações de16/32bits, offsets, padding e guardas. Usa o helper efetivo incluído no candidato e uma expectativa independente para cada byte. O harness de convidado upstream contém opções para execução de programas MIPS, estado e controles simulados; sua mera presença não prova execução bem-sucedida. A primeira tentativa observada parou porque o clang do NDK não tem backend MIPS utilizável. O agente nativo foi avisado para corrigir ferramenta/receita e registrar o resultado final, sem contabilizar essa tentativa como aprovação.


## Fechamento da revisão do candidato nativo

Artefato final após a correção de encerramento GLES: SHA256 `82c37f5d6bc02dbe81367e989d236a69ac5bfda378cae6fd7b47e8689a4280ff`,4.987.368bytes; patch SHA256 `6ca0a4d0bbe22b68dad3ff2ba33cc58492d6e7752c974b583b5d6aecea161f41`. O verificador foi executado novamente nesta revisão e passou. Os hashes anteriores registrados acima identificam a primeira versão examinada e foram superados por esta correção.

**Encerramento GLES:** o agente nativo reproduziu falha quando `context_destroy` chegava depois de `retro_unload_game`. O patch limpa `m_using_hardware_renderer` em `ReleaseHostDisplay`, após liberar o display; isso impede recriar GPU por software com o sistema desligado. Foi revisado também o caminho de contexto destruído durante a execução: a flag permanece válida nesse caminho e o fallback continua disponível. Os logs finais do nativo mostram ambos os cenários aprovados; o segundo executa dez frames adicionais por software antes do encerramento. Não se introduziu troca de renderizador ao fechar menu.

Os logs finais nativos no Moto mostram:64casos de bordas aprovados;113opções v0 e lifecycle; programa MIPS sintético original executando100frames por Software e GLES3; marcador/contadorRAM, roundtrip de estado e restauração do byteSRAM de ensaio; reset; chamadas dos tipos de controle digital/analógico. A ordem unload→destroy passa, assim como destroy→execuçãoSW→unload. Os callbacks de áudio entregam73.724quadros com **zero amostras não nulas**: a fixture é silenciosa, portanto não valida áudio audível ou ausência de estalos em jogos. O pedido Recompiler é confirmado como opção, sem perfil de execução do JIT. Não houve uso de save/BIOS/ROM do usuário nesses probes.

A evidência independente do coordenador em `build/ps1-arm32-20261210/gles-independent.log` mostra pedido `RETRO_HW_CONTEXT_OPENGLES3` primeiro e leitura GPU da fixture vermelha em60/60frames,320×232, PowerVR B-Series BXM-8-256 do Moto. Isso exercita GLES real nesse driver. Não é prova do Mali-G57 da TCL, gameplay comercial ou regularidade sustentada.

O problema VIXL `LICENCE` foi corrigido no coletor e arquivo empacotado/manifesto; outros avisos incluem Xbyak `COPYRIGHT`. O rótulo de indisponibilidade foi corrigido para não afirmar ARM32 para núcleos antigos com outras restrições deABI. Ambos os achados estão resolvidos no diff conferido.

O arquivo fonte correspondente precisa preservar os caminhos de reprodução dos probes: `tools/validation/ps1-arm32` mais o helper `tools/validation/psx-n64/core_lifecycle_probe.cpp`. Essa correção de caminho/dependência foi solicitada ao nativo antes de gerar o archive definitivo; a receita do binário em si é independente desses probes.

Conclusão da revisão estática e dos logs disponíveis: as correções examinadas são coerentes e os achados funcionais foram tratados. A candidata pode ser entregue como experimental com seus limites explícitos. Testes JVM finais foram reportados pelo coordenador como243aprovados; lint/APKs/assinatura e hash do archive definitivo ficam sob a verificação final do coordenador. Permanecem sem validação: TCL, jogos/discos reais, controles físicos, áudio audível, persistência de SRAM após relançar o app e desempenho/temperatura/fidelidade sustentados. Não há aprovação de desempenho na TCL nesta revisão.

**Archive definitivo conferido independentemente:** `C:/Temp/ps1a32-20261210/ps1-arm32-corresponding-source-631f0fb.tar.gz`, SHA256 `41d8b88128eba2b9952c7db5c4dbdbc68f8d98a9dfb7caeaa98d6b7a81c676ba`,1.290entradas. Confirmados caminhos de `run_native.py`, gerador da fixture, helper lifecycle, README/receita, VIXL LICENCE e header novo; sem `__pycache__`. Achado de caminhos/dependência resolvido no archive final. **ARCHIVE REVIEW PASS**.
