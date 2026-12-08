# VideoGame 1.17.20 — Cursor travado na grid TV e nas imagens dos detalhes

- **Tela principal TV travada exclusivamente na grid de jogos**: removida a focabilidade dos botões de filtro superiores (`#tv-catalog-visibility` e `#tv-repository-filter`, já operados por `SELECT` e `R3`), impedindo que o analógico esquerdo ou D-Pad saiam da grid de jogos ao subir.
- **Modal de detalhes com cursor exclusivo nas imagens e ações por atalho de botão**:
  - O cursor (analógico esquerdo / D-Pad) navega **somente pelas miniaturas da galeria** (botão fechar, ações e clones não capturam o cursor, permanecendo clicáveis por toque).
  - Atalhos diretos no controle dentro dos detalhes:
    - **A**: Baixar Agora
    - **Y**: Favoritar / Remover Favorito
    - **X**: Copiar Link
    - **L1**: Verificar Hash (quando já baixado)
    - **R1**: Excluir do Aparelho (quando já baixado)
    - **L3**: Ampliar foto / L3 novamente (ou **B**) voltar da ampliação
    - **Analógico direito ↕**: Rolar descrição completa
    - **B**: Voltar à grid
- Mantém integralmente o isolamento da Locadora em processo próprio (`:locadora`), cache em disco `cash/` com limpeza periódica e proteções de memória 32 bits da `1.17.19`.

## Validação
- Todas as 7 suítes Node da Locadora (incluindo `test_tv_grid_lock_and_modal.mjs`) aprovadas.
- Builds `1.17.20-DEBUG` (código `272`) para `armeabi-v7a` e `arm64-v8a` gerados com o mesmo pacote `com.swordfish.lemuroid.debug` e assinatura debug anterior.
