#!/usr/bin/env python3
# Icono placeholder para un plugin (issue #24).
#
# Genera icon.webp de 192x192 con un color pastel derivado del sha256 del
# `id` del manifest y la inicial del `name`. HONESTIDAD ANTE TODO: es un
# cuadrado de color con una letra, NO la marca del sitio (los logos de los
# sitios tienen dueño y no van al repo); sirve para que el plugin empaquete
# y se vea identificable mientras el autor no ponga un icono real (WebP de
# <= 512 px por lado). Si el autor quiere la marca real, que la consiga con
# permiso y la coloque a mano antes de construir.
#
# Determinista por construcción: mismo id + mismo name -> mismos bytes (mismo
# color, misma letra, mismo encoder WebP sin pérdida con effort fijo).
#
# Uso: python3 tools/plugins/gen_icon.py <dir-fuente-plugin> [--force]
# Sale 0 si el icono quedó generado (o ya existía sin --force), 2 ante error.

import colorsys
import hashlib
import json
import os
import sys

# Pillow es obligatorio para DIBUJAR (build_plugin.py sí funciona sin él);
# si falta, mejor un error claro que un icono roto a mano.
try:
    from PIL import Image, ImageDraw, ImageFont
except ImportError:
    Image = None

USO = "Uso: python3 tools/plugins/gen_icon.py <dir-fuente-plugin> [--force]"

LADO = 192

# Candidatos de fuente sans bold, en orden: primero el nombre pelado porque
# Pillow lo resuelve en los directorios de fuentes del sistema cuando está
# compilado con soporte de búsqueda; después las rutas típicas de
# Linux/Debian/Fedora; al final liberación/freefont como red. Si NINGUNA
# carga, se dibuja una marca geométrica (círculo + anillo): nunca se rompe.
FUENTES = (
    "DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/TTF/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu-sans-fonts/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf",
    "/usr/share/fonts/truetype/freefont/FreeSansBold.ttf",
)


def _a_255(rgb):
    return tuple(int(c * 255 + 0.5) for c in rgb)


def _colores(id_):
    """Fondo pastel y tinta oscura a partir del sha256 del id. Fondo de
    luminosidad alta y saturación moderada (un pastel legible), tinta del
    MISMO tono pero oscura: el contraste queda bien para cualquier tono que
    salga del hash, sin tener que medir nada."""
    digest = hashlib.sha256(id_.encode("utf-8")).digest()
    tono = digest[0] / 255.0
    saturacion = 0.38 + (digest[1] & 0x3F) / 255.0  # 0.38 .. ~0.63
    fondo = _a_255(colorsys.hls_to_rgb(tono, 0.86, saturacion))
    tinta = _a_255(colorsys.hls_to_rgb(tono, 0.26, saturacion))
    return fondo, tinta


def _inicial(nombre):
    """La primera letra del name, en mayúscula. Si el name arranca con algo
    que no es una letra (un dígito, un símbolo) se dibuja tal cual: el
    objetivo es identificar, no tipografiar bien."""
    texto = nombre.strip()
    return texto[0].upper() if texto else "?"


def _fuente(tamano):
    for candidato in FUENTES:
        try:
            return ImageFont.truetype(candidato, tamano)
        except Exception:
            # este candidato no existe en esta máquina: al siguiente
            continue
    return None


def _dibujar(id_, nombre):
    fondo, tinta = _colores(id_)
    imagen = Image.new("RGB", (LADO, LADO), fondo)
    dibujo = ImageDraw.Draw(imagen)
    fuente = _fuente(int(LADO * 0.54))
    if fuente is not None:
        # anchor "mm": centrado respecto a la caja del glifo, sin medir a
        # mano; cubre tildes y ascendentes mejor que un cálculo ad hoc
        dibujo.text((LADO // 2, LADO // 2), _inicial(nombre), font=fuente,
                    fill=tinta, anchor="mm")
    else:
        # sin ninguna fuente disponible: círculo lleno + anillo del mismo
        # tono. Menos lindo que una letra, pero válido y determinista; un
        # icono feo empaca mejor que un error.
        centro = LADO // 2
        dibujo.ellipse([centro - 52, centro - 52, centro + 52, centro + 52],
                       fill=tinta)
        dibujo.ellipse([centro - 70, centro - 70, centro + 70, centro + 70],
                       outline=tinta, width=14)
    return imagen


def main(argv):
    for flujo in (sys.stdout, sys.stderr):
        if hasattr(flujo, "reconfigure"):
            # por si el CI corre con locale C: preferimos una tilde mal
            # pintada a un crash de UnicodeEncodeError
            flujo.reconfigure(encoding="utf-8", errors="replace")

    if "-h" in argv[1:] or "--help" in argv[1:]:
        print(USO)
        return 0

    forzar = "--force" in argv[1:]
    resto = [a for a in argv[1:] if a != "--force"]
    if len(resto) != 1 or resto[0].startswith("-"):
        print(USO, file=sys.stderr)
        return 2
    dir_fuente = os.path.abspath(resto[0])

    if not os.path.isdir(dir_fuente):
        print("Error: no es un directorio: %s" % dir_fuente, file=sys.stderr)
        return 2
    if Image is None:
        print("Error: gen_icon.py necesita Pillow para dibujar el icono "
              "(pip install Pillow); build_plugin.py sí funciona sin él",
              file=sys.stderr)
        return 2

    ruta_manifest = os.path.join(dir_fuente, "manifest.json")
    if not os.path.isfile(ruta_manifest):
        print("Error: falta manifest.json en %s (gen_icon lee el id y el "
              "name de ahí)" % dir_fuente, file=sys.stderr)
        return 2
    try:
        with open(ruta_manifest, "r", encoding="utf-8") as fh:
            manifest = json.load(fh)
    except (ValueError, OSError) as err:
        print("Error: manifest.json no es un JSON legible (%s)" % err,
              file=sys.stderr)
        return 2
    if not isinstance(manifest, dict):
        print("Error: manifest.json debe contener un objeto JSON",
              file=sys.stderr)
        return 2

    # gen_icon NO valida el manifest entero: su único compromiso es el
    # icono. Del manifest solo necesita 'id' (semilla del color) y 'name'
    # (la inicial); la validación completa es cosa de build_plugin.py, que
    # corre después, cuando el icono ya existe (el icono es un campo
    # obligatorio: el orden natural es manifest -> gen_icon -> build).
    for campo in ("id", "name"):
        valor = manifest.get(campo)
        if not isinstance(valor, str) or not valor.strip():
            print("Error: campo '%s': falta o no es una cadena no vacía en "
                  "%s" % (campo, ruta_manifest), file=sys.stderr)
            return 2

    destino = os.path.join(dir_fuente, "icon.webp")
    if os.path.exists(destino) and not forzar:
        print("icon.webp ya existe en %s; use --force para regenerarlo"
              % dir_fuente)
        return 0

    imagen = _dibujar(manifest["id"], manifest["name"])
    try:
        # WebP sin pérdida y con effort fijo (method=6): mismos id+name ->
        # mismos bytes, siempre que la versión de Pillow/libwebp sea la
        # misma. lossless además respeta colores exactos, sin artefactos
        imagen.save(destino, "WEBP", lossless=True, method=6)
    except (OSError, ValueError) as err:
        print("Error: no se pudo escribir %s (%s)" % (destino, err),
              file=sys.stderr)
        return 2

    print("Icono generado: %s (%dx%d, WebP sin pérdida)"
          % (destino, LADO, LADO))
    print("Es un PLACEHOLDER (color del sha256 del id + inicial del name), "
          "no la marca del sitio")
    if isinstance(manifest.get("icon"), str) and manifest["icon"] != "icon.webp":
        print("Aviso: campo 'icon': el manifest referencia '%s' y gen_icon "
              "siempre genera icon.webp; renombre el archivo o actualice el "
              "campo" % manifest["icon"], file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
