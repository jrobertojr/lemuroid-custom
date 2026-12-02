# Instrumentação de navegação do Multiplayer

Validação isolada para build debug, sem dependência de bibliotecas de teste ou alterações no APK do produto. `build_probe.py` compila e assina a instrumentação com a chave debug do projeto; requer JDK 17, Android SDK 35/build-tools 35.0.0 e `JAVA_HOME`. O minSdk 26 é apenas do probe, não do app (23).

Executar somente com o app debug atualizado, em dispositivo de teste desbloqueado e sem partida em andamento:

```powershell
python tools/validation/multiplayer-navigation/build_probe.py
adb -s SERIAL install -r build/multiplayer-navigation-20261202/probe/probe.apk
adb -s SERIAL shell am instrument -w org.lemuroid.validation.dashboard/org.lemuroid.validation.DashboardNavigationProbe
adb -s SERIAL uninstall org.lemuroid.validation.dashboard
```

Exigir `result=PASS` e `INSTRUMENTATION_CODE: 0`: o código de saída do ADB sozinho não basta. Não desinstalar nem limpar os dados de `com.swordfish.lemuroid.debug`.

O probe abre MainTVActivity, limita a orientação somente nessa Activity e injeta a composição real de MultiplayerChatScreen por reflexão. Um servidor UDP no próprio dispositivo envia 170 mensagens simuladas. Nenhuma sala pública, ROM, save ou jogo é utilizado. Teclas virtuais percorrem frases, histórico, composição e Voltar; o teste inspeciona foco/rolagem na semântica Compose, rejeita B órfão e verifica que nenhuma mensagem foi enviada por engano e que o tema não mudou.

Capturas `files/multiplayer-navigation-probe.png` e, em falha, `files/multiplayer-navigation-failure.png` ficam no armazenamento privado do app para coleta via `run-as`. A Activity e o socket são fechados ao terminar. A instalação do produto por `adb install -r` deve preservar os dados.

Este teste verifica Android real com dados e teclas simulados. Não comprova controle físico, TV, áudio, gameplay, perda de rede ou estabilidade entre equipamentos.
