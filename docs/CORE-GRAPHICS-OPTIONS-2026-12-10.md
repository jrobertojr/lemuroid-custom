# Opções gráficas e de desempenho dos núcleos — 10/12/2026

## Comportamento

O menu do jogo na TV e no celular agora combina as opções traduzidas existentes com todas as demais definições válidas informadas pelo núcleo carregado. Isso inclui resolução, renderização, filtros, paletas, recompilação, trabalhadores, frameskip e demais controles quando o próprio núcleo os oferece. Não se inventam opções ausentes; núcleos sem definições mostram um estado explícito. Opções adicionais conservam seus nomes/valores originais.

Durante a partida: Menu do jogo → Configurações. Na biblioteca: X / Núcleo e desempenho deste jogo → Gráficos e desempenho do núcleo. Esse segundo acesso utiliza o último catálogo real descoberto pelo menu durante uma partida. Antes dessa descoberta, o acesso de recuperação já permite restaurar os padrões, inclusive quando uma escolha impede o jogo de iniciar.

Cada escolha é salva automaticamente, com confirmação de gravação e erro explícito em caso de falha. A simples leitura do menu não cria ajustes manuais. As escolhas novas são isoladas por sistema + CoreID + chave nativa, compartilhadas pelos jogos desse sistema que utilizam o mesmo núcleo. Elas prevalecem sobre os padrões e os cinco perfis. Preferências antigas continuam sendo lidas como fallback, sem migração destrutiva.

Todas as mudanças passam a valer na próxima abertura do jogo. Não se troca backend gráfico, JIT ou configuração de framebuffer no meio de uma sessão ao fechar o menu. O atalho transitório de tela do melonDS continua independente; sua seleção inicial é capturada das variáveis da abertura. Overrides necessários de uma sessão multiplayer mantêm a precedência já existente.

## Restaurar padrões

Há restauração com confirmação dentro do menu e antes da abertura do jogo. Remove somente as escolhas novas do núcleo/sistema e suprime a leitura legada para esse mesmo núcleo; os valores legados são conservados para outras implementações que compartilhem nomes de variáveis. O resultado é o padrão do aplicativo mais o perfil selecionado, com fallback para o padrão anunciado pelo núcleo. Não altera seleção de núcleo, perfil, controles, moldura, arte, SRAM ou estados. Cancelar é o foco inicial dos diálogos nativos de confirmação. O acesso de recuperação permanece utilizável sem catálogo.

## DuckStation e compatibilidade gráfica

DuckStation legado continua com Software/nativo por padrão nos perfis, mas suas opções de OpenGL, resolução e CPU ficam disponíveis para escolha manual. O código nativo reconhece a preferência OPENGLES3 do LibretroDroid e solicita GLES 3.0 antes de versões mais altas, evitando anunciar um contexto desktop OpenGL para uma superfície Android GLES. Versão nativa 573c837-lemuroid3, quatro ABIs e manifesto SHA256 atualizado. A receita remove símbolos numa pasta temporária curta antes de publicar o ELF, evitando falha MAX_PATH do LLVM no Windows.

O frontend atual usa OpenGL ES. Valores de backend Vulkan/Direct3D não são oferecidos como escolhas utilizáveis. A disponibilidade de um valor anunciado pelo núcleo não comprova desempenho, ausência de defeitos em todos os jogos ou suporte de todas as combinações no hardware do usuário. Nenhum padrão de emulação ou critério automático foi promovido com base em FPS presumido.

## Validação

- 238 testes JVM: 52 compartilhados + 186 do app, zero falhas/erros/skips. Nove testes novos cobrem isolamento, precedência determinística sobre legado/perfis, restauração, tipos armazenados, preservação de novos valores nativos mesmo com traduções parciais e APIs gráficas do frontend.
- DuckStation final: carregamento, registro de 51 opções e init/deinit em processos ARM32 e ARM64 no Moto G54. Renderizador, resolução e recompilador encontrados pela API original de opções. Sem ROM/BIOS carregada ou teste do renderizador em gameplay.
- Probe Android em Activity TV, com preferências inteiramente em memória: lista efetiva, seleção OpenGL, gravação na chave isolada, atualização do resumo, confirmação, Cancelar e restauração para o perfil. Dezenove critérios passaram; nenhum ajuste real do usuário foi gravado.
- Verificações finais de build/lint e publicação são registradas no relatório da versão.

Sem TV TCL, controle físico, comparação de FPS, áudio audível, gameplay nem validação de cada opção de cada núcleo nesta etapa. Os testes confirmam o mecanismo compartilhado e os caminhos exercitados; não certificam todas as combinações possíveis.
