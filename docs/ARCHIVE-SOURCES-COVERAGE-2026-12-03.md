# Fontes PS1/DOS e cobertura da Locadora — 03/12/2026

## Implementação

PS1 adiciona ia-ps1-arquivista (PS1 Arquivista), coleção PS1_US_CHD_Arquivista. Preserva ia-ps1-rip-chd-ck. As duas fontes alternam por R3/botão compartilhado e seus toggles são independentes. Fontes legadas/customizadas PS1 continuam fora da coleta, sem apagar configurações. Arquivos duplicados entre fontes mantêm identidades próprias; favoritos legados preservados pelo pipeline existente.

DOS adiciona ia-exodos (eXoDOS v5.2) exclusivamente para eXo/eXoDOS/*.zip da coleção exov5_2. Links apontam diretamente para o ZIP escolhido, sem archiveIdentifier nem resolução que possa selecionar outro pacote. Preserva fontes DOS existentes. Pacotes mantidos inteiros para DOSBox Pure; instalação, seleção de executável e ajustes podem depender do conteúdo. Nenhum gameplay foi validado.

Metadados exov5_2 de 2.199.281 bytes excedem o limite anterior de 2 MiB: esse coletor usa limite próprio de 4 MiB, dentro do teto nativo de 8 MiB, com cache de uma hora. Demais coletores conservam 2 MiB. Cards continuam em lotes24/janela240; isso não transforma a API Archive em paginação HTTP.

## Sondagem real

- PS1 Arquivista: 1491 CHDs, todos privados; item access-restricted-item=true. HEAD anônimo de 007 - The World Is Not Enough (US).chd retornou401. Cards informam bloqueio e download é recusado antes da fila. Não é fonte pública funcional no estado atual; não há autenticação Archive no app.
- eXoDOS: 7197 ZIPs no diretório solicitado, zero privados, sem restrição de item; HEAD de $100,000 Pyramid (1988).zip retornou200.
- Coletores de produção executados contra os metadados reais recuperaram exatamente os totais e respeitaram os limites; nenhum corpo de ROM foi baixado.

## Sistemas sem repositório próprio

Comparação dos 26 sistemas conhecidos pela Locadora com fontes built-in ativas por padrão e catálogo integrado com entradas. Não considera repositórios pessoais adicionados pelo usuário e não comprova disponibilidade contínua dos servidores.

| Sistema | ID Locadora |
| --- | --- |
| FinalBurn Neo | fbneo |
| MAME 2003-Plus | mame2003plus |
| Game Gear | gg |
| Sega CD / Mega CD | segacd |
| Neo Geo Pocket | ngp |
| Neo Geo Pocket Color | ngc |
| WonderSwan | ws |
| WonderSwan Color | wsc |

O catálogo MAME genérico não equivale a ROMsets compatíveis FBNeo/MAME2003Plus. O rótulo MAME0.260 da fonte não corresponde a um core novo instalado. Libretro/Homebrew/Universal-DB fornecem cobertura parcial para outros sistemas; existência de fonte não equivale a catálogo comercial completo nem a servidor saudável. Nintendo3DS tem Universal-DB homebrew, portanto não está sem fonte. Os 25 sistemas nativos foram conferidos por SystemID (aliases md/megadrive, sms/mastersystem, scd/segacd); a Locadora inclui adicionalmente mame genérico.

Evidências: build/archive-sources-20261203/source-coverage.json, archive-probe.json e actual-metadata-adapter-check.json. Validação/distribuição em docs/RELEASE-1.17.14.md.
