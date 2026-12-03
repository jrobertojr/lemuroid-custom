# VideoGame 1.17.13

- PS1: somente **PS1 Rip CHD**, da coleção https://archive.org/download/ps1-rip-chd-ck. A fonte anterior PS1 CHD USA foi retirada; configurações antigas não reativam outras fontes para PS1.
- PSP conserva somente **PSP CSO** e **PSP PSN**. O atalho **R3** continua alternando os repositórios do console atual, independentemente do filtro de baixados.
- Preservados jogos locais, saves, favoritos, paginação, navegação, perfis, núcleos e artes.

## Validação

196 testes JVM e 80 verificações JavaScript aprovados; lint sem erros (46 avisos e uma informação). Testes cobrem exclusividade do PS1 mesmo com fontes antigas/customizadas habilitadas, links diretos, caminhos inválidos, restrições e desativação da nova coleção.

Consulta em 03/12/2026: 1.652 arquivos CHD, nenhum marcado como privado, sem restrição no item; HEAD anônimo de uma amostra retornou HTTP 200 e tamanho esperado. Nenhum corpo de ROM foi baixado; não houve teste de integridade ou gameplay.

APKs ARM64 e ARMv7: versão 1.17.13-DEBUG/código 265, pacote com.swordfish.lemuroid.debug e assinatura anterior preservados. Moto G54 atualizado por adb install -r, sem limpar dados; Android confirmou versão1.17.13-DEBUG/código265. Sem teste visual, TV, controle físico ou gameplay nesta etapa. A disponibilidade futura da coleção depende do Internet Archive.
