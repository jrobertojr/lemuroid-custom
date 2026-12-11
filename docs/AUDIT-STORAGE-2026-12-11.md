# Auditoria de biblioteca, SAF, cache e downloads — 11/12/2026

Base da rodada: checkpoint publicado v1.17.27 / código 279, HEAD `3dfd807`. Alterações desta frente no workspace principal, sem commit próprio, instalação, ROM transferida ou preferência modificada. A integração e o Gradle completo pertencem ao coordenador.

## Falhas encontradas e correções

| Área | Causa e efeito anterior | Correção |
| --- | --- | --- |
| Scan SAF parcial | Um DocumentsProvider pode entregar cursor com `EXTRA_LOADING` ou `EXTRA_ERROR`, sem lançar exceção. A lista parcial podia terminar como scan completo e autorizar a limpeza de jogos não visitados. | Validar os extras antes de aceitar os itens; abortar o scan com IOException. O contrato já existente de `LemuroidLibrary` impede cleanup quando a coleta falha. |
| Travessia SAF | Fila baseada em remoção do primeiro elemento de uma lista deslocava o restante; IDs de diretórios repetidos permitiam visitas repetidas/ciclos de provedor. Cancelamento era percebido apenas nas emissões do Flow. | ArrayDeque, conjunto de IDs visitados e `ensureActive` entre diretórios/itens. Sem alegar tempo de startup medido. |
| Download parcial | Todo HTTP 2xx era aceito. Um 206 inesperado podia ser salvo como ROM completa, pois o Content-Length do próprio segmento coincidia com os bytes recebidos. | Recusar 206 e qualquer Content-Range. Esta implementação não solicita Range nem retoma segmentos. |
| Página de login salva como jogo | Uma fonte que responde HTML200 passava por verificação de status e tamanho. | Rejeitar tipos MIME HTML/XHTML antes de criar o temporário. Erro explica a possibilidade de login. |
| Nome fornecido pela ponte | SAF recebia nomes que podiam conter caminhos/controles. | Validar nome de arquivo final, impedindo barras, ponto/ponto-ponto e controles; títulos, acentos e espaços comuns continuam aceitos. O catálogo normalmente já envia basename. |
| Cancelamento de fila | Um item cancelado enquanto aguardava executor ainda resolvia/criava pasta e iniciava HTTP antes de verificar a flag. Havia janela de cancelamento antes do registro da conexão. | Verificar flag antes de resolver destino e depois de registrar conexão; parear atualização da flag e obtenção de conexão sob o mesmo lock da publicação. Desconectar fora do lock. |
| Exclusão nativa ampla | A ponte permitia apagar qualquer contentURI acessível, incluindo uma pasta, sem provar que era um jogo da biblioteca. | Resolver o documento e exigir URI exata presente no índice autoritativo, além de recusar diretório. A exclusão permanece de uma ROM e seu índice, sem apagar SRAM/savestates nem tracks adicionais por suposição. |
| Cache truncado após falha | ROMs/tracks SAF e extrações ZIP locais escreviam diretamente no caminho final. Uma desconexão/erro deixava `exists()` verdadeiro e a próxima abertura reutilizava cache incompleto. | Escrever em temporário exclusivo no mesmo diretório; fechar stream; publicar por rename apenas após cópia completa. Falha apaga somente o temporário e preserva destino anterior. Cache por URI+sistema não foi alterado. |
| ZIP sem entrada esperada | Fim da lista de entradas produzia erro de referência nula pouco informativo. | IOException explícita, sem publicar cache. Caminhos internos exatos de ZIP e subdiretórios de cache continuam suportados. |
| Descritores de disco | Se abrir um track posterior falhasse, os ParcelFileDescriptors dos anteriores já abertos não eram fechados. | Fechar entradas já abertas antes de propagar a falha. |
| Migração de cache | `copyTo(overwrite=true)` podia deixar destino parcial; destino dentro da origem podia realimentar a travessia. Temporários também eram migrados. | Usar a mesma cópia atômica; rejeitar árvores sobrepostas por caminho canônico; ignorar `.part`. A origem somente é removida após confirmação de tamanho. |

## Arquivos desta frente

- `lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/hub/LocadoraWebActivity.kt`
- `lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/hub/DownloadResponsePolicy.kt` (novo)
- `lemuroid-app/src/test/java/com/swordfish/lemuroid/app/shared/hub/DownloadResponsePolicyTest.kt` (novo)
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/StorageAccessFrameworkProvider.kt`
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/LocalStorageProvider.kt`
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/CacheMigrationManager.kt`
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/DirectoryListingGuard.kt` (novo)
- `retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/RomCacheWriter.kt` (novo)
- `retrograde-app-shared/src/test/java/com/swordfish/lemuroid/lib/storage/local/DirectoryListingGuardTest.kt` (novo)
- `retrograde-app-shared/src/test/java/com/swordfish/lemuroid/lib/storage/local/RomCacheWriterTest.kt` (novo)

## Validação executada

14 testes JVM passaram, compilados diretamente com Kotlin 1.9.24 / JDK17 e executados por JUnit4.13.2, sem iniciar Gradle concorrente. Log local: `build/audit-storage-20261211/pure-jvm-tests.txt`; runner descartável: `build/audit-storage-20261211/run_tests.py`.

Cobertura: binários completos/MIME ausente ou genérico; Range inesperado; HTML/login; nomes inválidos e títulos com acentos; cursor vazio completo versus cursor carregando/erro; cópia interrompida sem cache final; cópia interrompida preservando cache anterior; cópia completa com fechamento de entrada e bytes exatos; ZIP sem entrada; seleção exata da entrada; track ZIP com caminho interno e subpasta; árvores de migração iguais, ancestrais, descendentes e irmãs.

`git diff --check` passou na rodada. Build Android, testes de integração dos providers/Activity e lint final serão executados centralmente pelo coordenador; estes resultados não são declarados aqui como concluídos.

## Limitações e pendências reais

- Nenhum teste em TV/celular, USB real, download real de ROM, exclusão real ou descritores Android nesta frente. A política de exclusão e fechamento de descritores foi revisada em código; não equivale a teste de DocumentsProvider.
- Query SAF bloqueada dentro do provedor ainda pode demorar até retornar: o cancelamento cooperativo novo atua nos limites/itens, não força interrupção do processo do provedor.
- Cursor ainda carregando agora falha de forma conservadora; uma nova sincronização é necessária quando o provedor terminar. Não há promessa de retry automático imediato.
- Não há inferência de formato por assinatura do corpo nem validação universal por hash: conteúdo incorreto anunciado como octet-stream pode continuar exigindo detecção pelo emulador/fonte. HTML é recusado pelo Content-Type declarado.
- Caches truncados produzidos por versões anteriores não são identificáveis universalmente por `exists()`; esta correção impede novas publicações parciais, sem apagar caches/ROMs arbitrariamente.
- Morte abrupta de processo pode deixar temporário `.part` no cache; ele não entra no fast path do nome final e não é migrado. Não foi criada limpeza automática agressiva.
- A fila de downloads continua vinculada à Activity. Sem retomada persistente em background inventada nesta auditoria.
- A publicação do cache usa rename no mesmo diretório, preservando a atomicidade habitual de filesystem local; não representa transação entre provedores SAF distintos. O download SAF mantém seu `.part` e rename existentes.
- Perfis, molduras, seleção de core, saves, artes, JS, versões/Gradle, DirectoriesManager e regras de pasta canônica foram preservados por esta frente.

## Referências primárias consultadas

- [Android DocumentsContract — EXTRA_LOADING / EXTRA_ERROR](https://developer.android.com/reference/android/provider/DocumentsContract): sinalização de listagem de provedor ainda carregando ou com erro.
- [RFC9110 — 206 Partial Content](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.3.7): semântica de resposta com representação parcial.
