# Validação da Locadora TV

`test_tv_paging.mjs` verifica lotes/janela/foco com DOM simulado. `test_catalog_shortcuts.mjs` usa o roteador real com doubles de entrada. `test_menu_routes.mjs` executa main.js em VM e verifica troca de páginas, foco inicial, isolamento de atalhos e invalidação de respostas antigas. Não comprovam layout nem controle físico.

## Probe Android

Requer JDK17, AndroidSDK35/build-tools35.0.0 e JAVA_HOME. O minSdk26 pertence somente à instrumentação, não ao produto (23).

```powershell
python tools/validation/locadora-tv/build_layout_probe.py
adb -s SERIAL install -r build/locadora-tv-layout-20261202/probe/probe.apk
adb -s SERIAL shell am instrument -w org.lemuroid.validation.locadoralayout/org.lemuroid.validation.LocadoraLayoutProbe
adb -s SERIAL uninstall org.lemuroid.validation.locadoralayout
```

Executar no app debug atualizado, aparelho desbloqueado, sem partida ou download em andamento. Exigir `result=PASS` e `INSTRUMENTATION_CODE: 0`; saída0 do ADB sozinha não basta. Não limpar/desinstalar o app principal.

O probe abre a LocadoraWebActivity empacotada, limita a orientação apenas à Activity e lê DOM/medidas pelo WebView real. Teclas virtuais percorrem Menu/Configurações/detalhes e verificam retorno ao mesmo card. Não chama download/exclusão, não escolhe preferências e compara o tema antes/depois. A abertura normal da Locadora pode consultar catálogo e biblioteca pelas rotas existentes. Capturas e relatório ficam em `files/locadora-layout-probe.png` e `.json`, ou `locadora-layout-failure.png` em falha, no armazenamento privado do app, para coleta via run-as.

Activity encerrada ao terminar. Isso comprova WebView e bridge reais no aparelho testado; não TV/controle físico, gameplay ou estabilidade de rede.
