# VideoGame 1.17.26

Código Android 278; pacote `com.swordfish.lemuroid.debug` e assinatura anteriores preservados, para atualização pelo próprio app sobre 1.17.25/código277.

## Alterações

- Multiplayer: porta direta correta/validada, falha explícita de porta ocupada, lifecycle e reconexão do lobby, confirmação sem repetição e foco/rolagem corrigidos. Detalhes e ações acessíveis também por remoto simples. [Diagnóstico](AUDIT-MULTIPLAYER-2026-12-10.md), [implementação](MULTIPLAYER-POLISH-2026-12-10.md).
- Botões menores na TV; Fechar/Cancelar substituídos pelo indicativo B Voltar nos diálogos compartilhados. Celular preserva alvos de toque e usa menu Ações para organizar funções.
- Jogar/Locadora: resolvedor compartilhado restaurado no WebView, galeria protege imagens válidas e ignora callbacks antigos, cancelamento/timeout ajustados. Onze índices locais com 17.778 nomes/155 KB comprimidos ampliam matching de PS1, DOS e outros sistemas, sem distribuir imagens novas. [Implementação](GAME-MEDIA-RELIABILITY-2026-12-10.md), [pesquisa de bancos](GAME-MEDIA-SOURCES-RESEARCH-2026-12-10.md).

## Validação e limites

260 testes JVM (195 app + 65 shared), zero falhas/erros/skips; 33 subtests Node e oito critérios de atalhos aprovados. Lint: zero erros, 48 avisos e três informações, sem aumento em relação à release anterior. Índices e galeria comparados byte a byte com os assets empacotados; extensão `.idx` evita transformação automática de gzip pelo AAPT. Versão, assinatura, pacote, ABI única e hashes dos cores adicionais conferidos pelo empacotador. Resultado final dos testes, lint e artefatos registrado em `build/release-1.17.26/validation-summary.json`. Probes Android de navegação foram preparados/compilados, mas não executados: o usuário pediu expressamente para não instalar nada. Nenhuma instalação em celular, Quest ou TV nesta entrega; sem teste físico, gameplay entre aparelhos ou estabilidade prolongada. Não se promete conexão ou catálogo infalíveis.

Os índices locais são nomes Libretro verificados, não uma nova base independente de imagens. Outras fontes públicas e APIs foram pesquisadas; credenciais, atribuição e identificação exata impedem ativá-las indiscriminadamente. A descrição continua usando os fornecedores compartilhados existentes, sem sinopses de jogos diferentes.

N64 em desenvolvimento por outra sessão permanece fora desta release. Perfis, molduras, escolhas de core, saves e artes aprovadas preservados. Fontes correspondentes dos binários PSX/N64/PS1 já existentes acompanham os APKs.

## Distribuição

[Release v1.17.26](https://github.com/jrobertojr/lemuroid-custom/releases/tag/v1.17.26): APK ARMv7 para TCL ARM32 e ARM64 para dispositivos compatíveis, duas fontes correspondentes, resumo de validação e SHA256SUMS. Nomes de ABI explícitos, código crescente e pacote/assinatura conferidos pelo empacotador. Cache de consulta de atualização de 15 minutos mantido.
