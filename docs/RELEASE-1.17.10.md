# VideoGame 1.17.10 — Locadora TV

Versão1.17.10-DEBUG/código262, pacote com.swordfish.lemuroid.debug e mesma assinatura anterior. Implementa a organização visual aprovada pelo usuário. Relatório: [Locadora TV](LOCADORA-TV-LAYOUT-2026-12-02.md).

## Validação

- 195 testes JVM aprovados (153 app/42 compartilhados), sem falhas, erros ou ignorados.
- 65 verificações JavaScript aprovadas, incluindo seis novas de rotas/foco/cancelamento do Menu.
- Lint: zero erros,47avisos e1informação, mesma contagem anterior.
- Builds ARM64/ARMv7 concluídos, pacote/código/assinatura/ABI, ZIP,19arquivosWeb,15imagenslauncher e cópia binária do portal conferidos. Lista de bibliotecas nativas preservada por ABI.
- Navegador1280×720 e1920×1080: cinco colunas e dez cards inteiros; retrato390×844 preservou o layout móvel. Catálogo empacotado, bridge/armazenamento/biblioteca simulados; nenhuma exclusão real.
- MotoG54 atualizado por-r, sem limpeza de dados; SHA256 do APK instalado idêntico ao artefato ARM64 final.
- Instrumentação Android real passou10critérios com o WebView empacotado e bridge nativa: modoTV, colunas responsivas, rodapé, armazenamento, primeirocard, XMenu/focoBiblioteca, Borigem, Configurações/retorno, Adetalhes/B e tema preservado. Viewport WebView960×432/quatrocolunas, conforme fallback compacto. Teclas virtuais, não controle físico. Nenhum download, exclusão, gameplay ou escolha de preferência.

## Artefatos

| ABI | Bytes | SHA256 |
| --- | ---: | --- |
| arm64-v8a | 89,479,961 | `036fcaff254603a2984e16c671e906451e6c4990499038927c9970250c16b25c` |
| armeabi-v7a | 83,782,435 | `c2b0334b71f752ed3f47e4d10600a471662d804dbb41cea9eee96902e491bbef` |

Assinatura SHA256: ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8.

A primeira rodada JVM encontrou uma corrida de observação no teste de aviso do chat: publicação no StateFlow precede o callback. Corrigida a espera pelo callback com o mesmo awaitUntil/limites, mantendo os asserts e a implementação Multiplayer. Rodada final completa aprovada.

## Limites

Sem TV ou controle físico. A instrumentação no telefone não equivale a experiência na TV nem comprova todos os temas/hardwares. Perfis, molduras, núcleos, saves, fontes e transporte Multiplayer preservados. Evidências locais em build/locadora-tv-layout-20261202.

Release: https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.10
