# Auditoría de peso del APK (issue #22, spec §2).
#
# Un APK es un zip: suma el tamaño COMPRIMIDO de cada entrada, agrupado por
# tipo de contenido (dex, arsc, res/, assets/, lib/, META-INF/, otros). El
# tamaño comprimido es la cifra honesta: aproxima lo que el usuario descarga
# de la tienda, no lo que ocupa instalado.
#
# Uso: python3 tools/audit/apk_weight.py <ruta-del-apk>

import os
import sys
import zipfile

LIMITE_BYTES = 30 * 1024 * 1024  # techo duro del presupuesto de peso (spec §2)

GRUPOS = [
    "Código (dex)",
    "Tabla de recursos (arsc)",
    "Recursos (res/)",
    "Assets",
    "Librerías nativas (lib/)",
    "Firma (META-INF)",
    "Otros",
]

USO = "Uso: python3 tools/audit/apk_weight.py <ruta-del-apk>"

def grupo_de(nombre):
    """Clasifica una entrada del zip en su grupo de auditoría."""
    base = nombre.rsplit("/", 1)[-1]
    if base.startswith("classes") and base.endswith(".dex"):
        return "Código (dex)"
    if base == "resources.arsc":
        return "Tabla de recursos (arsc)"
    if nombre.startswith("res/"):
        return "Recursos (res/)"
    if nombre.startswith("assets/"):
        return "Assets"
    if nombre.startswith("lib/"):
        return "Librerías nativas (lib/)"
    if nombre.startswith("META-INF/"):
        return "Firma (META-INF)"
    return "Otros"

def main(argv):
    if len(argv) != 2:
        print(USO, file=sys.stderr)
        return 2
    ruta = argv[1]
    if not os.path.isfile(ruta):
        print("Error: no existe el archivo: " + ruta, file=sys.stderr)
        print(USO, file=sys.stderr)
        return 2

    pesos = dict.fromkeys(GRUPOS, 0)
    try:
        with zipfile.ZipFile(ruta) as apk:
            for info in apk.infolist():
                pesos[grupo_de(info.filename)] += info.compress_size
    except zipfile.BadZipFile:
        print("Error: no es un APK válido (zip corrupto): " + ruta, file=sys.stderr)
        return 2

    total = sum(pesos.values())
    print("| Grupo | Tamaño (KB) | % del total |")
    print("|---|---|---|")
    for grupo in GRUPOS:
        kb = pesos[grupo] / 1024.0
        pct = 100.0 * pesos[grupo] / total if total else 0.0
        print("| %s | %.1f | %.1f%% |" % (grupo, kb, pct))
    print("| **Total** | %.1f | 100.0%% |" % (total / 1024.0))
    print()
    veredicto = "OK" if total < LIMITE_BYTES else "EXCEDE"
    print("Total comprimido: %.2f MB (límite: 30 MB) — %s"
          % (total / (1024.0 * 1024.0), veredicto))
    return 0

if __name__ == "__main__":
    sys.exit(main(sys.argv))
