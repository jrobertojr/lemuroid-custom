# VideoGame 1.17.22 — Núcleos PS1/N64

PS1 recebe **Beetle PSX, Beetle PSX HW e DuckStation (Libretro legado)**. Nintendo 64 recebe **Mupen64Plus legado**. As opções já existentes continuam disponíveis, com os mesmos padrões e escolhas salvas.

No DuckStation, **Forçar widescreen vem ativado, com proporção 16:9**. A opção pode ser desligada no menu do jogo; jogos 2D ou com cenários pré-renderizados podem apresentar distorções. Essa integração utiliza a última versão oficial com interface Libretro, identificada como legada, e não o DuckStation independente atual.

Os novos núcleos PS1 exigem BIOS. Beetle usa `scph5500.bin`, `scph5501.bin` e `scph5502.bin` conforme região; nenhuma BIOS acompanha o aplicativo. O DuckStation legado não lê PBP: utilizar outro núcleo para esse formato.

## Validação

- 229 testes JVM aprovados (47 compartilhados + 182 do aplicativo), sem falhas ou testes ignorados.
- Lint: zero erros, 46 avisos e uma informação.
- 16 bibliotecas nativas compiladas para os quatro ABIs e verificadas por arquitetura/SHA256.
- Oito testes isolados no Moto G54: quatro núcleos × ARM32/ARM64, com carregamento, opções no formato v0 utilizado pelo frontend, inicialização e encerramento aprovados.
- APKs ARM32/ARM64 conferidos por integridade ZIP, arquitetura única, bibliotecas correspondentes ao manifesto, pacote/código e assinatura.

**Limites:** não houve partida real, áudio audível, controle físico, teste de SRAM/estado em jogo ou teste na TCL nesta etapa. x86/x86_64 tiveram validação estática. Não há medição de FPS nem garantia de ganho de desempenho ou compatibilidade de todos os jogos.

## Atualização

Código Android **274**, versão **1.17.22-DEBUG**, pacote `com.swordfish.lemuroid.debug`. Assinatura anterior preservada: `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`.

| APK | Destino | Bytes | SHA256 |
| --- | --- | ---: | --- |
| VideoGame-1.17.22-armeabi-v7a.apk | TCL/Android ARM32 | 94.672.228 | `56c1345c8a65d9a9cc13be887613b9757a1a563ce80fabfe9bad3134157625c7` |
| VideoGame-1.17.22-arm64-v8a.apk | Android ARM64 | 98.453.126 | `658da80282f4482c5f8f5194c7beee3e161fe2333b0d07f138cdb020ac2817cf` |

Os arquivos `VideoGame-1.17.22-psx-n64-sources.zip` e `SHA256SUMS.txt` acompanham a distribuição para fontes correspondentes, modificações, reprodução e integridade. A instalação por `-r` no Moto G54 preserva os dados; a conferência final da instalação fica em `build/psx-n64-20261210/installation.json`.

Detalhes: [integração e limites](PSX-N64-CORES-2026-12-10.md), [fontes e reconstrução](../lemuroid-core-psx-n64/README.md).
