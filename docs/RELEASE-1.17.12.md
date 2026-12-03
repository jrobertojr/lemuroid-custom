# VideoGame 1.17.12

- Locadora: nova fonte **PS1 CHD USA**, limitada ao diretório solicitado. O Internet Archive marca os 2.000 arquivos observados como restritos; o app informa o bloqueio e não inicia um download público impossível.
- PSP: somente **PSP CSO** e **PSP PSN**.
- **R3** (clique no analógico direito) alterna **Todos / repositórios do console atual**. Também há botão na TV, seletor no celular e tecla **R**. A escolha é independente de ocultar baixados e mantida por console durante a sessão.
- Preservados paginação, favoritos, biblioteca, foco e trabalho paralelo concluído de caches, leitura em lotes, imagens, renderização e navegação.
- Integração corrigida para permitir nova tentativa de BIOS após falha, evitar falsa falta de espaço em downloads concorrentes e inicializar os serviços essenciais antes da interface. A Locadora aguarda a ponte Android antes de consultar fontes e configurações.

## Validação

196 testes JVM e 79 verificações JavaScript aprovados; lint sem erros (46 avisos e uma informação). Navegador: TV1280×720 com cinco colunas/dez cards inteiros, TV compacta960×432 e celular390×844. Dados de armazenamento e respostas de catálogo dos testes visuais são simulados.

APKs ARM64 e ARMv7 mantêm pacote `com.swordfish.lemuroid.debug`, assinatura anterior e versão1.17.12-DEBUG/código264. O atualizador foi verificado com as classes reais para reconhecer a versão nova e selecionar o APK compatível. SHA256 e identificação do build acompanham os arquivos.

Sem TV, celular ou controle físico disponíveis nesta etapa; nenhuma ROM foi baixada/excluída e nenhum gameplay foi validado. As otimizações integradas não constituem evidência de ganho sustentado de FPS. Downloads ainda dependem de espaço, permissões e disponibilidade dos servidores.
