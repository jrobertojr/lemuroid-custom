# VideoGame 1.17.25

Código Android 277; pacote com.swordfish.lemuroid.debug e assinatura anteriores preservados. Atualização por cima de 1.17.23/1.17.24, sem limpeza de dados.

## Alterações

- Pasta global SAF compartilhada por Central, Jogar, Locadora, Multiplayer e scanner; migração legada identificada, renovação da mesma concessão e aviso com seletor direto quando indisponível. [Relatório](GLOBAL-ROM-FOLDER-AND-LOADING-2026-12-10.md).
- Portal aprovado nos carregamentos nativos/Web; sem mudança de ícone, splash principal ou temas aprovados.
- Biblioteca aberta por X/Menu restrita ao sistema selecionado, pesquisa local por título/arquivo, normalização de acentos/caixa, botão Limpar e atalho de busca do controle. Campo estável, paginação24 e índices corretos de detalhes/exclusão. [Relatório](LOCADORA-LIBRARY-SEARCH-2026-12-10.md).
- Inclui a integração PS1 ARM32 experimental já concluída no outro trabalho: seleção manual adicional, isolamento, fonte correspondente e hashes. Nenhuma promoção a padrão. [Integração e limites](PS1-ARM32-TCL-DEVELOPMENT.md), [auditoria posterior](PS1-ARM32-PERFORMANCE-AUDIT-2026-12-10.md).

## Validação

Builds FreeDynamicDebug ARM64/ARMv7 aprovados. 251 testes JVM (186 app + 65 shared), zero falhas/erros/skips; 41 verificações JS aprovadas. Lint: zero erros, 48 avisos e três informações, triagem dos avisos adicionais no relatório da pasta global.

Biblioteca: 14 critérios em 1280×720 e 14 em 390×844 no navegador com DOM/CSS/motor de foco reais e fixtures locais; assets desses testes idênticos aos dois APKs finais. Pasta/carregamentos: 27 critérios Android reexecutados e aprovados na 1.17.25, incluindo as três entradas reais da Central, B, seletor, pasta real legível, renovação e preservação das concessões READ/WRITE. O probe temporário foi removido após o teste. Nenhuma verificação de segurança Android foi desativada.

Moto G54 recebeu277 por-r; hash do APK instalado confere com o ARM64 publicado. ABI única, ZIP íntegro, versão/pacote/assinatura e hashes de todos os cores PSX/N64 adicionais, incluindo o candidato PS1 somente no ARMv7, conferidos pelo empacotador. Sem teste físico na TCL, controle físico, teclado virtual Android, gameplay, áudio audível ou download/exclusão real de ROM nesta entrega. Não se promete ganho de desempenho do core experimental na TV.

## Distribuição

[Release v1.17.25](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.25), com APKs VideoGame-1.17.25-armeabi-v7a.apk (TCL ARM32) e VideoGame-1.17.25-arm64-v8a.apk, fontes correspondentes PSX/N64/PS1 experimental, resumo de validação e SHA256SUMS. Evidências locais completas em build/release-1.17.25.

Versão 277 supera builds locais 276; tag v1.17.25 e nomes de ABI explícitos são compatíveis com a política do atualizador. O cache de consulta existente é de 15 min; a publicação não modifica essa regra. Emulação, perfis, molduras, seleção manual, SRAM/saves e arte aprovada foram preservados. A opção experimental e a auditoria previamente commitadas foram mantidas, sem incorporar novas otimizações não validadas.
