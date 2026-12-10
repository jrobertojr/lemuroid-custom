# Validação da pasta global e da marca de carregamento

O probe abre a Activity de TV no telefone, substitui temporariamente apenas a preferência Harmony por um proxy em memória e restaura a referência original ao terminar. Não apaga ROMs/saves, não escolhe uma pasta real nova e não remove concessões SAF.

Verifica o aviso, cancelamento, botão B, bloqueio das três entradas reais da Central, ação que abre o seletor Android, permissão persistida de uma pasta já acessível, retenção de concessões e equivalência dos pixels da marca nativa/Web. O teste da concessão real é explicitamente sinalizado como não executado se nenhuma pasta legível existir.

Compilar com `python tools/validation/rom-folder/build_probe.py` e JAVA_HOME apontando ao JDK17. Instalar o APK temporário gerado e executar a instrumentação `org.lemuroid.validation.romfolder/org.lemuroid.validation.RomFolderProbe`. Desinstalar o pacote temporário ao concluir.

A lista de verificações e `realReadableGrantTested` devem ser conservados com as evidências. O proxy de memória não comprova, sozinho, persistência entre processos; essa parte é coberta pela implementação Harmony compartilhada, revisão dos leitores/escritores e testes JVM da migração. A Activity TV no telefone e teclas virtuais não equivalem a teste físico na TCL/controle.
