# VideoGame 1.17.8 — navegação por controle

Versão Android `1.17.8-DEBUG`, código `260`, pacote `com.swordfish.lemuroid.debug`. Mantém a assinatura de atualização anterior. APKs separados ARMv7 e ARM64; a TV de referência usa ARMv7.

Mudanças e limites: [polimento de controle](CONTROLLER-POLISH-2026-12-01.md). Referências oficiais e revisão independente: [pesquisa](CONTROLLER-DASHBOARD-RESEARCH-2026-12-01.md).

## Validação

- 187 testes JVM aprovados (145 app, incluindo seis de movimento espacial, e 42 compartilhados), sem falhas, erros ou ignorados.
- 59 verificações JavaScript aprovadas, incluindo 16 de controle.
- Navegador 1280×720 com dados simulados: fluxo Biblioteca, movimento por linhas, confirmação segura e retorno de modal; nenhum arquivo real excluído.
- Lint: zero erros, 47 avisos e uma informação; contagem de avisos preservada da base 1.17.7.
- Builds, pacote, assinatura, ABIs e conteúdo dos APKs: evidências em `build/controller-polish-20261201`.
- Publicação e seleção dos APKs pelo atualizador: evidências JSON e harness Java executando classes de produção no mesmo diretório.

## Escopo

Preserva emulação, núcleos, saves, cinco perfis, molduras e artes. O trabalho local de outro chat em Multiplayer permanece fora desta release. O relatório de pesquisa registra os riscos de foco/consulta assíncrona encontrados nesse WIP; não declara esses riscos corrigidos.

Não houve TV/celular disponível, instalação, controle físico, gameplay ou áudio audível nesta etapa. Testes automatizados e navegador não substituem validação física dos temas e controles Android.

Release: https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.8

## APKs verificados

| ABI | Bytes | SHA256 |
| --- | ---: | --- |
| arm64-v8a | 89.321.576 | `6031125ddbb2e9d160ceb11badabe4baf0139ecb171bdefabd729c2f8380a369` |
| armeabi-v7a | 83.690.423 | `204af8eac898a4513551a86a816f44a7cdc6d7267d60cda6ef472ddc5590fc21` |

Ambos: 19 arquivos Web e 15 imagens de launcher conferidos contra o fonte, lista de bibliotecas nativas preservada por ABI em relação à 1.17.7, ZIP íntegro e assinatura SHA256 `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`. Builds ARMv7 e ARM64 concluídos. As contagens de imagens não equivalem a inspeção física do launcher.
