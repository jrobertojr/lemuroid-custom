# Locadora — carregamento progressivo e jogos baixados

## Comportamento

- Celular e TV começam com 24 cards e acrescentam lotes de 24 perto do fim da lista. No celular a sentinela acompanha o scroll; na TV também há antecipação nas últimas linhas ao navegar com o controle. O botão **Carregar mais** permite avançar quando a observação automática não está disponível.
- A grade mantém no máximo 240 cards por janela. Ao atingir esse limite aparecem os controles para os próximos títulos e para retornar. Isso evita acumular milhares de elementos e imagens numa TV de pouca memória, mantendo todo o catálogo acessível.
- O filtro **Todos / Não baixados / Baixados** fica salvo e é compartilhado pelos layouts móvel e TV. Também se aplica à busca de jogos. **Não baixados** oculta os jogos reconhecidos na biblioteca local; não apaga ROMs nem remove jogos da biblioteca.
- Downloads concluídos pelo Android atualizam o índice local e os filtros. Apenas iniciar um download pelo navegador não comprova que o arquivo foi salvo. O reconhecimento utiliza os critérios existentes de nome/sistema da biblioteca.
- Os jogos disponíveis no JSON local aparecem antes da conclusão das fontes externas. Cada fonte acrescenta seus resultados quando responde; a prioridade configurada e a deduplicação são preservadas. Um indicador informa que as fontes ainda estão sendo consultadas.
- Cards existentes são preservados quando o catálogo só cresce; foco e posição são mantidos nas atualizações. Se o jogo focado sair pelo filtro, a TV seleciona o vizinho disponível.

## Limites

Esta implementação pagina a apresentação dos cards e libera os resultados por fonte. Os arquivos JSON e os conectores que não oferecem paginação continuam transferindo seu índice de metadados completo. Não é uma paginação HTTP universal nem uma medição de desempenho no hardware da TV.

As alterações são nos assets da Locadora. Perfis de emulação, núcleos, saves, molduras e artes não foram alterados por este trabalho. As mudanças locais anteriores foram preservadas.

## Validação

Os testes Node cobrem publicação antecipada, fonte lenta, múltiplos observadores compartilhando a requisição, prioridade/deduplicação, invalidação de requisições antigas, links de download após expulsão do cache, identidade de objetos externos, cache de reconhecimento local, lotes, filtros e limites de DOM. Os testes das interfaces usam DOM simulado e não substituem o navegador.

**20 testes aprovados**, incluindo seis cenários de concorrência entre scan, registro de download e exclusão. Scans compartilham a execução e reaplicam as mutações ocorridas durante a leitura; um pedido de rescan completo durante uma leitura comum permanece pendente para a próxima passagem. A conclusão de um scan antigo não pode apagar um download novo nem ressuscitar um arquivo excluído.

Comando reproduzível:

```powershell
node --test tools/validation/locadora-repos/test_locadora_repos.mjs tools/validation/locadora-repos/test_library_sync_races.mjs tools/validation/locadora-mobile/test_mobile_paging.mjs tools/validation/locadora-tv/test_tv_paging.mjs
```

No navegador, o catálogo SNES mostrou inicialmente 24 de 954 títulos. Na TV, avançar do card 47 com seta para baixo acrescentou o terceiro lote e manteve o foco no card 51 (72 cards). No layout móvel de 412×915, a navegação acrescentou lotes; o filtro Baixados esvaziou a lista sem arquivos locais e a preferência permaneceu após recarregar. As capturas estão em `build/locadora-paging-20261130`.

O navegador também confirmou o limite de 240 cards, o avanço para 241–264 e o retorno, além do filtro Baixados na busca. Sete módulos alterados passaram por `node --check`; `git diff --check` não apontou erros.

## Builds

`assembleFreeDynamicDebug` passou para ARM64 e ARMv7, mantendo versão local 1.17.2/código254 e a assinatura debug existente. Os 16 assets JavaScript/CSS de cada APK foram comparados byte a byte com a árvore de trabalho; integridade ZIP, ABI exclusiva e assinatura foram conferidas. Logs, capturas e `apk-verification.json` estão em `build/locadora-paging-20261130`.

| APK | Bytes | SHA256 |
| --- | ---: | --- |
| `VideoGame-v1.17.2-locadora-arm64-v8a.apk` | 89.429.027 | `a5c87c2aad11fbffc31bbfa54eb16fe4a44567b4c3cc3e31347754df84b57902` |
| `VideoGame-v1.17.2-locadora-armeabi-v7a.apk` | 83.708.933 | `81b3030e417c495feb41a332f57e8fecb5212c099f4ee93f6bc53cc38e2f1b83` |

Não foi publicada nova release nesta etapa.

Sem celular ou TV disponíveis para instalação e teste físico nesta etapa. Não foi feito download de ROM nem medida de tempo/FPS nesses dispositivos.
