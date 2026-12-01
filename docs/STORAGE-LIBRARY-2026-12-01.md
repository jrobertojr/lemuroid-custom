# Locadora: armazenamento e biblioteca — 01/12/2026

## Comportamento

A Locadora mantém uma faixa fixa com armazenamento usado, disponível ao aplicativo e capacidade total. Mostra separadamente o dispositivo e o volume de destino quando diferentes; identifica o mesmo sistema de arquivos por st_dev. O destino acompanha o console selecionado e o jogo aberto em detalhes. A consulta não cria pastas e atualiza a cada 5 segundos enquanto a página está visível, além dos eventos de download, exclusão e mudança de configuração.

Volumes locais SAF do ExternalStorageProvider são consultados por StatFs; um provedor sem estatísticas confiáveis permanece como espaço não informado. Nunca se substitui o espaço desconhecido de um pendrive/nuvem pelo espaço interno. `availableBytes` representa o que aplicativos podem usar, enquanto usado é total menos blocos livres; blocos reservados podem causar diferença na soma. Referência: [Android StatFs](https://developer.android.com/reference/android/os/StatFs).

Antes de criar o arquivo .part ou consumir o corpo da resposta, o download verifica o Content-Length final. Se ausente, usa o tamanho do catálogo como estimativa, permitindo crescimento com nova verificação por bloco. Reservas compartilhadas descontam os bytes restantes de outros downloads no mesmo volume e não descontam novamente os bytes já escritos. A escrita de cada bloco e a atualização contábil são atômicas entre downloads. O fechamento libera a reserva; não exclui arquivos publicados. Falta de espaço produz mensagem com necessário/disponível e não substitui ROM existente.

## Biblioteca e Jogar

A biblioteca usa o mesmo Room de Jogar e recebe títulos/capas já indexados. Não consulta catálogos nem artes online para montar a lista local. Um observer independente da Activity mantém o snapshot enquanto a Locadora está aberta; consultas locais a cada 15 segundos capturam indexações concluídas depois da abertura, conservando revisão/cache/foco quando os dados são iguais.

Removida a listagem SAF que reaplicava a raiz global a diversos consoles. Apenas um snapshot autoritativo completo permite limpar itens ausentes; respostas parciais/erros preservam dados anteriores. O journal conserva downloads ainda não indexados e exclusões ainda não reconhecidas por snapshots atrasados. Documentos com nomes iguais têm identidades por URI. A TV pagina 24 itens, sem a antiga limitação de 80, e oferece Excluir com confirmação. A exclusão física confirmada retira a URI exata do índice; não apaga SRAM nem savestates.

O observer também remove do Room registros da mesma URI reinseridos por um scan anterior à exclusão. O DELETE tem predicado `lastIndexedAt <= deletedAt`, protegendo uma ROM baixada novamente e indexada posteriormente mesmo quando uma emissão antiga chega atrasada. O journal é do processo; a confirmação de exclusão física continua sendo necessária antes de qualquer remoção de índice.

A Biblioteca mostra os jogos das pastas configuradas reconhecidos pelo scanner, não arquivos arbitrários de todas as pastas do aparelho. CSO PSP continua dependendo de pasta PSP/metadados conforme documentação existente. A primeira indexação e arquivos recém-copiados ainda dependem da sincronização; jogos já indexados não esperam rede.

## Compatibilidade e limites

A verificação usa APIs disponíveis no minSdk 23. O uso inadvertido de DocumentsContract.isTreeUri (API 24) encontrado no lint de 1.17.6 foi substituído pela identificação do segmento tree na URI, com getTreeDocumentId já disponível em API 21. Android mínimo preservado.

Downloads continuam vinculados à Activity. Tamanho desconhecido e provider sem capacidade não permitem garantir antecipadamente que uma ROM caberá. Espaço pode mudar por outros apps; erros reais do provedor continuam tratados. Não houve ROM baixada, exclusão de arquivo real, instalação nem controle físico nesta etapa. Os testes visuais utilizaram 105 documentos e capacidades simulados em servidor local, sem acesso a ROMs do usuário.

## Validação

Os resultados finais de builds, lint, testes e assinatura estão em RELEASE-1.17.7.md e BUILD-INFO.json da release.
