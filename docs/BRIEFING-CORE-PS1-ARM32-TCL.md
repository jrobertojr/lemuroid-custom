# Briefing de execução — núcleo adicional PS1 para ARM32/TCL

Data: 10/12/2026. Projeto: Lemuroid / VideoGame.

## Pedido do usuário

Ao receber do usuário a instrução para executar este briefing, organizar um time real de agentes, desenvolver uma derivação de um núcleo de PS1 orientada ao hardware abaixo e integrá-la como **mais uma opção de núcleo no aplicativo**.

Buscar o melhor equilíbrio verificável de desempenho, fidelidade, áudio e estabilidade. Preservar todos os núcleos atuais, escolhas do usuário, biblioteca, saves, artes, molduras e os cinco perfis. Não substituir automaticamente o núcleo padrão.

Este documento é a passagem de contexto para a implementação em outra sessão. Sua criação não iniciou o desenvolvimento do núcleo. O escopo é PS1/PSX; N64 fica fora desta etapa.

## Resultado esperado

Uma variante com fonte, alterações técnicas justificadas, compilação reproduzível e identificação própria, selecionável na TV e no celular compatível. Nome de trabalho: **PS1 ARM32 — Experimental**. Definir o nome final sem sugerir certificação da TCL, da Sony ou dos autores da base.

O desenvolvimento deve ir além de renomear um binário ou modificar presets. Configuração e compilação são experimentos válidos, mas devem ser identificadas como tais. Só atribuir ganho ao código quando a comparação comprovar esse ganho. Se a base já for eficiente e uma tentativa não melhorar o resultado, documentar e retirar a tentativa; não inventar uma otimização para justificar o novo núcleo.

## Hardware de referência

Fonte principal: [TV-HARDWARE.md](TV-HARDWARE.md), medido em 19/11/2026. Revalidar dados variáveis quando houver acesso.

- TCL identificada pelo Android como Smart TV Pro; código comercial exato não confirmado.
- SoC reportado Amlogic AMLT963D4, quatro CPUs, CPU ARMv8.
- Android 12/API 31 aceita **somente aplicativos ARM32**: armeabi-v7a/armeabi; lista de ABIs de 64 bits vazia.
- Mali-G57; OpenGL ES 3.2 reportado. Vulkan 1.1 anunciado pelo firmware, sem validação prática.
- Aproximadamente 1,87 GiB de RAM visível, classe comercial de 2 GB. Memória livre e espaço de armazenamento registrados são históricos, não valores atuais.
- Tela física reportada 4K, com override Android 1080p. Medir a superfície efetiva; não presumir renderização4K.
- IP histórico 192.168.15.78, ADB 5555. Pode ter mudado; a TV não estava disponível nos últimos trabalhos.
- ROMs do usuário ficam em pendrive; verificar o caminho efetivamente usado na partida antes de atribuir lentidão ao USB.

O Moto G54 USB pode validar carga de binários, integração, menus e processos ARM32. Ele **não substitui** a TCL para comprovar desempenho, comportamento do driver Mali ou temperatura sustentada. Identificar o aparelho antes de instalar; não alterar outros dispositivos conectados.

## Evidência do usuário e hipótese inicial

O usuário instalou um APK de 32 bits do DuckStation na própria TV e relatou bom desempenho. Não foram registrados versão exata, jogo, renderizador, resolução nem métricas desse APK.

Usar esse relato como referência de investigação, sem convertê-lo em benchmark. Quando possível, identificar o APK e suas configurações no aparelho, sem reinstalar ou apagar seus dados. Comparar o mesmo jogo, região, trecho e resolução no aplicativo independente e no nosso app.

Pode haver perdas no núcleo, na interface Libretro ou na apresentação/áudio do frontend. Se a perda estiver na integração, corrigi-la com evidência e contabilizar o ganho nessa camada; não atribuir tudo a um fork novo.

## Ponto de partida do repositório

Ler primeiro o AGENTS.md atual e preservar alterações locais. O estado conhecido ao escrever este briefing é:

- Release v1.17.23, código 275, commit `5c744c885db64533211331d8c6f482f6fe7b28dd`.
- Branch dessa entrega: `codex/core-graphics-options`. Revalidar HEAD; outros chats podem ter avançado o projeto.
- PS1 oferece PCSX ReARMed, SwanStation, Beetle PSX, Beetle PSX HW e DuckStation Libretro legado. PCSX ReARMed continua padrão.
- A última entrega passou 238 testes JVM, lint sem erros / 45 avisos / 1 informação e 19 critérios de menus em processos ARM32 e ARM64 no Moto. Isso não comprovou gameplay ou ganho de FPS na TCL.

Leitura obrigatória:

- [TV-HARDWARE.md](TV-HARDWARE.md).
- [PSX-N64-CORES-2026-12-10.md](PSX-N64-CORES-2026-12-10.md).
- [CORE-GRAPHICS-OPTIONS-2026-12-10.md](CORE-GRAPHICS-OPTIONS-2026-12-10.md).
- [RELEASE-1.17.23.md](RELEASE-1.17.23.md).
- [GAME-LAUNCH-PREFERENCES.md](GAME-LAUNCH-PREFERENCES.md).
- [Módulo de núcleos PS1/N64](../lemuroid-core-psx-n64/README.md), manifesto, patches e receita de compilação.
- AGENTS.md e demais relatórios relevantes encontrados no projeto atual.

## Time de agentes

O usuário solicita explicitamente **um time real de agentes nesta futura sessão**. Usar a ferramenta de subagentes disponível, respeitando o limite de concorrência. Não apenas narrar a existência de uma equipe. Se essas ferramentas não estiverem disponíveis, informar a limitação e assumir as funções sem fingir delegação.

Sugestão para quatro vagas: coordenador principal e três especialistas simultâneos, reaproveitando especialistas em fases posteriores.

1. **Pesquisa e diagnóstico:** comparar bases e configurações; identificar versão do APK independente; construir o plano de medição; revisar licenças, suporte ARM32/GLES e custos de manutenção.
2. **Nativo ARM32/GPU:** investigar recompilador, caminhos NEON, renderização, sincronizações, cópias e alocações; implementar alterações pequenas, mensuráveis e reversíveis no fonte selecionado.
3. **Integração e testes:** cuidar do módulo Android/Libretro, CoreID, catálogo, configurações, reset, isolamento de dados e testes de regressão.
4. **Coordenador:** decidir pela evidência, manter contratos entre os agentes, integrar, testar independentemente e comunicar o diagnóstico. Ao liberar uma vaga, solicitar revisão independente do diff e das evidências a outro agente.

Dar propriedade clara de arquivos a cada agente. Não deixar dois agentes editarem simultaneamente o mesmo manifesto, perfil ou arquivo de catálogo. Pesquisa inicial pode ocorrer em paralelo; escolha da base precede otimizações específicas. Cada agente deve devolver alterações, medições, limites e riscos reais.

Usar subagentes dentro desta sessão, sem criar novos chats de usuário como substituto da equipe. Manter atualizações de progresso úteis durante trabalhos demorados.

## Escolha da base

Pesquisar fontes primárias atuais e comparar com as revisões efetivamente integradas. Fontes iniciais:

- https://github.com/libretro/swanstation — derivação Libretro de DuckStation, com recompilador ARM32 e renderização por hardware.
- https://github.com/stenzek/duckstation — distinguir o aplicativo atual do antigo port Libretro e verificar licença da revisão exata antes de reutilizar código.
- https://github.com/notaz/pcsx_rearmed — referência de implementação já otimizada para ARM.

Nosso DuckStation é o upstream `573c8370d75d38e922fa7b9f99d9c87c1f913c5d`, anterior à remoção da interface Libretro, com patches locais. Não é o DuckStation standalone atual nem SwanStation renomeado. A versão modificada atual anuncia `573c837-lemuroid3`.

Antes de escolher, apresentar ao coordenador uma comparação de: suporte ARM32/JIT, GLES, compatibilidade, estado de manutenção, integração, formatos de disco, estados, SRAM e licença. Fixar o commit escolhido. Identificar dependências e manter fonte correspondente, avisos e instruções de reprodução.

Não pressupor que uma versão mais nova ou um núcleo mais antigo é mais rápido. Não começar reescrevendo todo o emulador: selecionar uma base e intervir nos gargalos encontrados.

## Diagnóstico e otimização

Antes de alterar o desempenho, estabelecer baseline reproduzível na TV quando disponível:

1. Registrar app/core/commit, opções efetivas, perfil, resolução, BIOS autorizada, identificação do jogo, trecho e duração.
2. Medir velocidade emulada, quadros apresentados, regularidade/p95 do tempo de quadro, falhas de áudio, consumo de memória e utilização CPU/GPU quando acessível.
3. Comparar nosso DuckStation em Software e em OpenGL, SwanStation e PCSX ReARMed; incluir o APK independente quando identificado. Evitar uma matriz enorme: começar com uma triagem e aprofundar os candidatos relevantes.
4. Separar inicialização, shaders frios, cache quente e execução sustentada. Manter condições comparáveis; registrar limites de coleta e aquecimento.
5. Alterar uma hipótese por vez e comparar novamente. Guardar o experimento e o motivo de manter ou retirar a mudança.

FPS apresentado não é velocidade emulada. Jogos nativos de30FPS não devem ser classificados como lentos apenas por não apresentarem 60 imagens diferentes. Resultados de probes sem limitador não provam fluidez sustentada no app. Quatro CPUs não tornam toda a emulação paralelizável.

Prioridades de investigação: uso real do recompilador ARM32, retornos caros ao interpretador, caminhos vetoriais, sincronizações CPU/GPU, leituras de framebuffer, alocações/cópias, criação de shaders e apresentação/áudio no frontend. Ajustar compilação ao hardware somente após confirmar capacidades; flags do compilador não otimizam automaticamente o código gerado pelo JIT.

Evitar alterações globais de matemática, temporização ou coerência de código sem testes de correção. Não obter uma aparência de ganho por acelerar a emulação, descartar quadros/áudio, desativar efeitos necessários ou quebrar jogos. Frameskip, quando oferecido, deve ser opção explícita e sua troca de fluidez deve constar dos resultados.

A fidelidade ao PS1 original e melhorias como resolução maior, widescreen e PGXP precisam de avaliação separada. Melhorias visuais devem permanecer configuráveis; verificar jogos 2D e fundos pré-renderizados. Conservar o widescreen padrão já solicitado para o DuckStation existente. Definir e documentar os padrões do novo core sem alterar o antigo.

## Integração como núcleo adicional

- Criar branch/worktree isolado com prefixo `codex/`, partindo da base atual. Não sobrescrever trabalhos locais ou reaproveitar cegamente worktrees temporárias de outros chats.
- Adicionar identidade própria, biblioteca nativa e nome de versão. Acrescentar CoreID ao fim da enumeração; não reorganizar valores antigos.
- Manter os cinco núcleos PS1 atuais e todas as escolhas existentes. O novo será selecionável manualmente por sistema e por jogo, na TV e no celular compatível, sem virar padrão automaticamente.
- O candidato pode ser inicialmente exclusivo de processos ARM32, com indisponibilidade explícita nos demais. Preservar o suporte geral do app às quatro ABIs; não oferecer uma biblioteca de 32 bits a um processo de 64 bits nem trocar silenciosamente de núcleo. Verificar os mecanismos de compatibilidade já usados pelo app.
- Manter minSdk 23 e a identidade de pacote/assinatura necessária para atualizações. Não reduzir a compatibilidade global para admitir o candidato.
- Fonte fixado, patches revisáveis, receita de build, dependências Android, licenças e manifesto SHA256. Não depender de um `.so` sem proveniência.
- Usar fontes/caches temporários em caminhos curtos no Windows para NDK/CMake, sem apagar ou resetar diretórios de outras tarefas.

Arquivos para localizar e revisar antes de editar:

- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/CoreID.kt`.
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/PsxN64CoreConfigs.kt` e catálogo efetivo de GameSystem.
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/core/CoreVariablesManager.kt` e GameLoader.
- `lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/game/viewmodel/GameViewModelRetroGameView.kt`.
- `lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/coreoptions/` e seleção de núcleos TV/mobile.
- Módulos nativos existentes e `tools/validation/psx-n64/`, `tools/validation/core-options/`.

## Contratos existentes que devem ser preservados

**Libretro:** LibretroDroid 0.14 usa a API original de opções/v0. O patch Duck converte definições v1 para v0 com padrão primeiro e strings estáveis. Registrar callbacks antes de init; conferir controles digital/analógico, SRAM, disco e estado. O frontend atual utiliza GLES; não oferecer Vulkan como funcional apenas porque o firmware o anuncia.

**GLES Duck:** preservar o reconhecimento de `RETRO_HW_CONTEXT_OPENGLES3` e a solicitação GLES 3.0 antes de versões superiores. Sua correção atual passou init/opções, mas ainda não teve gameplay/GPU validado na TCL.

**Configurações:** expor opções reais do novo core no mecanismo compartilhado de gráficos/desempenho, com salvamento e reset dentro e fora da partida. Novos ajustes usam o namespace `cv_<sistema>_extra_<CoreID>__<chave>`. Abrir o menu não grava overrides. Valores manuais prevalecem sobre perfis; aplicar mudanças na próxima abertura, sem trocar renderer/JIT/framebuffer ao fechar o menu. Não esconder valores novos por falta de tradução.

**Perfis:** preservar os cinco níveis, valores/ordinais legados, precedência jogo > sistema > geral e heurísticas do Automático. O Automático mantém sua seleção entre os três níveis intermediários. Criar opções próprias do novo core para cada perfil, com Equilibrado como referência nativa e diferenças justificadas nos extremos. Não prometer precisão máxima e custo mínimo simultaneamente. Molduras, decoração e escolhas de tema continuam independentes.

**Dados:** estados devem ter isolamento pelo novo CoreID e versão de formato. Arquivos nativos próprios, como cartões secundários/cache, precisam de diretório separado. Seguir o pipeline existente de SRAM; qualquer importação compatível requer cópia/backup e conferência, sem apagar ou sobrescrever progresso original. Não compartilhar cegamente estados binários entre forks. Realizar testes com dados de ensaio, nunca arriscar o único save do jogador.

**Multiplayer:** não anunciar o novo núcleo como se fosse DuckStation/SwanStation oficial para forçar conexão. Identidade, opções e estados precisam de compatibilidade real. Sem validação, apresentar a limitação do candidato e preservar o funcionamento dos núcleos atuais. Não trocar o núcleo do usuário em silêncio.

## Validação e critérios de aceite

1. Núcleo adicional integrado e selecionável nos aparelhos/processos compatíveis; padrões e escolhas anteriores preservados.
2. Build reproduzível, ABI/dependências/hash e origem conferidos. Carga, callbacks, opções, init/deinit e formatos anunciados verificados.
3. Opções e reset funcionam na TV/mobile, incluindo recuperação antes da partida. Conferir retenção do valor ao anexar preferências ao PreferenceDataStore e ausência de overrides criados por leitura. Não aninhar PreferenceCategory diretamente em PreferenceCategory.
4. Testar abertura/saída, controles digital e analógico, áudio, memory card, salvar/carregar estado e reinício usando dados seguros. Verificar falhas reais, não apenas retorno de init.
5. Comparar um pequeno conjunto representativo de jogos autorizados: 2D, 3D, efeitos/framebuffer e um trecho que o usuário considera lento. Manter baseline comparável e documentar jogos/configurações.
6. Definir metas quantitativas depois do baseline, antes de avaliar o candidato. Comprovar ganho onde houver gargalo e ausência de regressões materiais de gráficos, áudio, velocidade e saves nos cenários cobertos.
7. Respeitar velocidade original, perfis e escolhas manuais; documentar diferenças entre fidelidade e aprimoramentos visuais.
8. Executar os testes apropriados e lint; corrigir falhas e fazer revisão independente do diff. Não repetir suites já aprovadas sem mudanças ou preocupações que justifiquem nova execução.
9. Registrar explicitamente o que não foi testado. Sem TCL disponível, avançar com fonte, integração, builds e testes em outros ambientes, mas entregar como candidato experimental; a meta de desempenho/fidelidade na TV continua pendente de medição real.

Usar conteúdo autorizado do usuário ou homebrew licenciado nos testes; não distribuir BIOS ou ROMs junto do core. Não prometer porcentagem de ganho, 60 FPS universais ou superioridade sobre o APK independente antes das medições.

## Entregáveis da sessão

- Código e núcleo adicional integrado, com commits claros e alterações nativas explicadas.
- Relatório `docs/PS1-ARM32-TCL-DEVELOPMENT.md` com base escolhida, alternativas avaliadas, hipóteses, alterações, benchmark antes/depois e limitações.
- Resultados reproduzíveis, comandos/scripts e evidências relevantes, sem dados pessoais desnecessários.
- APK de teste ARMv7 com pacote/assinatura compatíveis; demais APKs do app permanecem funcionais conforme a política de ABIs.
- Fonte correspondente e receita de compilação para distribuição dos binários.
- Diagnóstico final em linguagem simples: o que melhorou, onde não melhorou, precisão/áudio/saves, jogos testados e trabalho pendente.

O usuário atualiza aparelhos por releases GitHub. Se a nova sessão tiver autorização para publicar, preparar versão/código superiores ao último publicado, verificar assinatura/pacote/ABI e incluir fontes/hashes; revalidar a versão remota para evitar conflito com outro chat. Não transformar resultado experimental sem teste na TCL em alegação de validação completa. A ausência de publicação não deve impedir a entrega do código e do APK candidato.

## Como iniciar

Na nova sessão, o usuário pode enviar:

> Leia `docs/BRIEFING-CORE-PS1-ARM32-TCL.md` e execute o desenvolvimento descrito. Crie o time real de agentes, preserve o trabalho existente e implemente esse núcleo como uma opção adicional no app. Avance com o que estiver disponível e diferencie testes de integração de desempenho comprovado na minha TCL.
