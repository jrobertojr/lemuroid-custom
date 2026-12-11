# Auditoria de mídia e catálogo — 11/12/2026

Escopo: JavaScript da Locadora, biblioteca local, pipeline compartilhado de capas/descrições e cache. Complementa o checkpoint 1.17.27. Nenhuma instalação, consulta a ROM completa, exclusão de arquivo real do usuário ou alteração de emulação.

## Defeitos encontrados e corrigidos

1. **Capa personalizada de outro documento:** `GamePresentationRepository.findLocal` aceitava URI explícita desconhecida e então caía no único arquivo de mesmo nome. Uma nova cópia ainda não indexada podia receber a capa personalizada de outra cópia. URI explícita agora exige correspondência exata de documento e sistema; a pesquisa sem URI continua permitida quando inequívoca. Teste JVM cobre URI desconhecida, pesquisa legada sem URI e pesquisa somente por URI.
2. **Falso “baixado” entre consoles na pasta compartilhada:** o caminho de compatibilidade `defaultFiles` pesquisava todos os documentos pelo título, sem delimitar plataforma. Agora cria índice por console, inferido da extensão/nome interno do ZIP ou `consoleId` fornecido, uma única vez por snapshot. Arquivos não classificados permanecem na Biblioteca, mas não comprovam download de qualquer console. Snapshot Android atual normalmente publica `filesByConsole` e `defaultFiles` vazio; o defeito era no caminho de compatibilidade. Regressão cobre SNES/GBA com mesmo nome, NES ausente, ZIP sem identidade e substituição do snapshot.
3. **Registro duplicado de download:** evento de progresso `completed` registrava arquivo sem URI; a resposta final registrava de novo com URI SAF, criando duas identidades temporárias/journal redundante. Progresso agora apenas atualiza a fila. Somente a resposta final de publicação registra o documento. Resposta sem `ok=true` e URI deixa a entrada com falha, sem inventar jogo instalado.
4. **Transferência ativa desaparecia da fila:** acima de 100 entradas, `pop()` removia indiscriminadamente a mais antiga, inclusive download em andamento que precisava receber progresso/cancelamento. Limite agora remove somente histórico terminal. Se houver mais de 100 transferências ativas elas permanecem rastreáveis até terminar; o limite é de retenção de histórico, não um limite do transporte.
5. **Limpeza do cache podia apagar arquivos alheios:** indexadores SAF/local de `cash/` admitiam qualquer nome e a rotina de TTL podia excluir uma arte ou anotação colocada nessa pasta. Agora só nomes gerados pelo cache (24 caracteres hexadecimais, sufixo numérico padrão de duplicata SAF opcional e extensão de imagem conhecida) entram no índice e na poda. Teste JVM cria arquivos temporários antigos não pertencentes ao cache e exige preservação. Duplicatas geradas pelo provider como `hash (1).png` recuperam a chave original; a indexação retém os bytes mais recentes, remove duplicatas gerenciadas antigas e não duplica sua contabilização. A pasta e política de tamanho/TTL continuam as existentes.

## Verificação executada

`node --test` sobre os sete `test*.mjs` de `tools/validation/locadora-repos`: **66 testes aprovados**, zero falhas. Incluem os quatro novos testes de identidade/plataforma e fila, além das regressões existentes de cache, snapshots incompletos, journal, paginação progressiva, fontes/restrições, galeria assíncrona e índices de arte.

Três testes JVM novos em `GamePresentationRepositoryTest` e `CoverDiskCacheTest`; execução Gradle centralizada pelo agente principal (não executada em paralelo por este agente). Somente arquivos temporários dos testes são criados/excluídos.

## Inspeções e limites

- Preservados os índices compactos `.idx`, correspondência por sistema/sequência, fallback comum de Jogar/Locadora, restrições de fontes e separação entre screenshot e imagem da Wikipedia.
- Mantidos cache limitado, singleflight, proteção contra metadata antiga em modal reaberto, callbacks de imagem atribuídos ao elemento/foto e recuperação limitada de erro da imagem principal. As regressões existentes passaram.
- Sem novas APIs, credenciais incorporadas ou fontes com redistribuição incerta.
- Não foi medida fluidez, memória no hardware real nem cobertura percentual de capas. Disponibilidade remota, nomes incorretos/ambíguos e variantes raras continuam limites reais. Não é uma garantia de correspondência infalível.
- O seletor de pasta/contratos nativos de armazenamento e emulação ficaram sob responsabilidade dos demais agentes; não foram editados aqui.
