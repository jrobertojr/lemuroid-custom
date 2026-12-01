# Probe real dos cinco perfis

Compila uma instrumentação independente usando SDK/JDK locais, assinada com a debug.keystore existente. A instrumentação só deve ser instalada em um dispositivo de teste autorizado com `com.swordfish.lemuroid.debug` e a implementação dos cinco perfis já instalada.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-17.0.18.8-hotspot'
python tools/validation/performance-profiles/build_probe.py
adb -s DEVICE install -r build/five-profiles-20261130/probe/probe.apk
adb -s DEVICE shell am instrument -w -e profile BALANCED -e core SNES9X org.lemuroid.validation.profiles/org.lemuroid.validation.ProfileRenderingProbe
```

Executar separadamente para QUALITY, BALANCED, PERFORMANCE, MAX_QUALITY e MAX_PERFORMANCE; cores SNES9X e GENESIS_PLUS_GX. Um processo por execução, pois o backend LibretroDroid tem singleton nativo. Os defaults esperam Goof Troop e Streets of Rage 2 já no cache do aparelho original; `-e rom caminho/relativo/a/cache` permite outro arquivo autorizado. Não baixa nem distribui ROMs.

O probe configura o core/shader real e GameSurfaceBudget, captura a superfície por PixelCopy, verifica imagem não vazia, salva/restaura estado em memória e pausa/retoma a View. Diretórios de SRAM/system são isolados em cache/profile-render-probe; nenhum pipeline de autosave da biblioteca é usado e as preferências não são escritas. O resultado imprime PASS ou erro. PNGs ficam no cache do app e devem ser extraídos com run-as, preservando binários ao redirecionar.

Restaure qualquer orientação temporariamente fixada antes do teste. Capturas não comprovam fluidez/velocidade emulada nem ausência de erros em todos os jogos. Este probe foi compilado, mas ainda não executado por falta do telefone na rodada de 30/11/2026; validar o próprio probe junto com a futura execução.
