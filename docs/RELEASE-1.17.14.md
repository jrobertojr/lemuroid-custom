# VideoGame 1.17.14

- PS1: adiciona **PS1 Arquivista**, mantendo **PS1 Rip CHD**; R3 alterna Todos e as duas fontes. Arquivista está restrita no servidor: os 1491 CHDs consultados são privados e a amostra anônima retornou401. O app informa o bloqueio antes de baixar.
- DOS: adiciona **eXoDOS v5.2**, com7197 ZIPs individuais da pasta solicitada; amostra pública respondeu200. Links diretos preservam o pacote escolhido; compatibilidade/instalação de cada jogo não foi validada.
- Auditoria de fontes documentada em docs/ARCHIVE-SOURCES-COVERAGE-2026-12-03.md: oito sistemas sem fonte própria padrão.
- Preserva PSP CSO/PSN, biblioteca, saves, núcleos, perfis, molduras, artes, paginação e atalhos existentes.

## Validação

196 testes JVM,83 verificações JavaScript e execução dos coletores com metadados reais. Lint sem erros,46 avisos e uma informação. Sem ROM baixada, gameplay, TV ou controle físico testados.

APKs ARM64 e ARMv7, versão1.17.14-DEBUG/código266, pacote com.swordfish.lemuroid.debug e assinatura anterior preservados. MotoG54 atualizado por adb install -r sem limpar dados; Android confirmou código266. Sem teste visual das novas fontes no aparelho. SHA256 e BUILD-INFO acompanham a release.
