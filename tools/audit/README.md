# Auditoría de peso del APK (issue #22)

`apk_weight.py` mide el peso real de un APK: agrupa el tamaño **comprimido**
de las entradas del zip (código dex, `resources.arsc`, `res/`, `assets/`,
`lib/`, `META-INF/` y otros), que es lo que el usuario descarga, y lo imprime
como tabla markdown en KB con porcentajes, el total en MB y el veredicto
frente al techo duro de 30 MB (spec §2).

```bash
python3 tools/audit/apk_weight.py app/build/outputs/apk/release/app-release.apk
```

Solo necesita Python 3 estándar (zipfile, sys, os). Los resultados alimentan
la tabla de peso del README del proyecto y el seguimiento de la issue #22.
