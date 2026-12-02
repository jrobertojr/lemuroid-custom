# VideoGame 1.17.9 — navegação Multiplayer

Versão `1.17.9-DEBUG`, código `261`, pacote `com.swordfish.lemuroid.debug`, mesma assinatura anterior. Relatório de problemas, tratamento e limites: [diagnóstico Locadora/Multiplayer](MULTIPLAYER-NAVIGATION-DIAGNOSIS-2026-12-02.md).

## Verificação

- 195 testes JVM: 153 app e 42 compartilhados, sem falhas, erros ou ignorados.
- 59 verificações JavaScript da Locadora aprovadas (51 Node, paginação TV/mobile e seis atalhos).
- Lint: zero erros, 47 avisos e uma informação, mesma contagem da base.
- Builds FreeDynamicDebug ARMv7/ARM64 concluídos; APKs ZIP íntegros, ABIs separadas, 19 arquivos Web e 15 imagens de launcher conferidos contra o fonte.
- Moto G54: instalado por atualização `-r` da 1.17.6/código258 à 1.17.9/código261, sem limpeza de dados. MainActivity iniciou em amostras frias isoladas de 2.127 ms e 4.522 ms (esta após a instrumentação); não são benchmark nem garantia de tempo típico.
- Teste nativo no Moto G54: dez critérios aprovados, incluindo foco real Compose, rolagem do histórico, X/B no diálogo, A sobre Voltar, B pareado e soltura órfã, zero mensagens enviadas e tema preservado. Activity de TV com servidor UDP local, 170 mensagens e teclas virtuais; não controle físico. Rodada final repetida após corrigir leitura obsoleta da árvore de acessibilidade no harness. Evidências em `build/multiplayer-navigation-20261202/native-probe.log` e `native-chat-controller.png`.

## APKs

| ABI | Bytes | SHA256 |
| --- | ---: | --- |
| arm64-v8a | 90,113,549 | `b963f795e88aaba8b74119a6d4b1d020def3623bb149a6d887204b3cf8da3325` |
| armeabi-v7a | 83,782,681 | `48f7f18c2a4baa315d8dd2b78749de8eb7779f61e6a634ee7a496e36137a093a` |

Assinatura SHA256: `ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8`. Lista de bibliotecas nativas preservada em relação à 1.17.7 por ABI; não equivale a comparar gameplay de todos os cores.

## Integração e limites

O checkpoint 8e142a5 preservou os oito arquivos do trabalho de Multiplayer anteriormente local. Foram revisados e integrados com os ajustes desta candidata. A aceitação de estados binários por console foi retirada: sem os quirks reais do core, a plataforma deve coincidir. Testes novos de chat e preservação da sequência INPUT usam servidores locais simulados. Nenhum dado de ROM/estado de jogo do usuário foi necessário.

Sem TV/controle físico, gameplay, áudio audível ou sessão sustentada entre equipamentos reais. Testes de rede locais não garantem compatibilidade com todas as versões de servidor/core/ROM. Preservados perfis, molduras, escolhas de núcleos, saves e artes.

Release: https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.9
