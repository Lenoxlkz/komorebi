#!/usr/bin/env python3
# Empaquetado de plugins (issue #24): directorio fuente -> repo/plugins/<id>-<version>.zip
#
# La app re-valida todo al instalar (PluginInstaller / PluginManifestParser,
# spec §7.2 y §7.4). Este constructor existe para que un plugin mal hecho no
# llegue al repo: reproduce aquí, antes de publicar, las mismas reglas que la
# app aplicaría después, y agrega las que solo tienen sentido del lado del
# repo (tope de tamaño del ZIP, orden de entradas, determinismo, claves
# desconocidas de nivel superior).
#
# Qué valida y qué no, con honestidad:
#   - Los campos requeridos siguen EXACTAMENTE a PluginManifestParser.kt: id
#     con la misma regex, name no vacío, version entero JSON >= 1 (sin
#     coercer "4" ni 4.5), type manga|anime, baseUrl https, matches no vacío
#     y https-only, icon como nombre de archivo simple presente en el dir.
#   - Los opcionales se validan por tipo (block lista de cadenas, checker.mode
#     json|rss|dom, reader.images cadena, video.sniff lista no vacía, ...).
#     Los selectores internos (detail.title, checker.items, ...) NO se
#     validan: §8 los lee directo del manifest y ningún chequeo local puede
#     saber si un selector le pega a un sitio real.
#   - detail.urlPattern se compila como regex de PYTHON. Eso es solo un
#     chequeo de sintaxis razonable, no una garantía: la app lo ejecuta con
#     new RegExp(...) de JavaScript, y los dialectos no son equivalentes
#     (lookbehind, grupos con nombre, escapes). Puede compilar acá y explotar
#     allá, y viceversa. Está documentado como lo que es: una red para typos.
#   - Las claves de nivel superior desconocidas son error duro: un typo no
#     puede colarse al repo como feature silenciosa. Dentro de los objetos
#     anidados no se aplica la misma regla, porque el esquema de cada capa
#     evoluciona por su lado y la app las lee con opt*, que tolera.
#   - El icono debe ser un WebP legible de <= 512 px por lado (el mismo tope
#     que WebpDimensions.kt aplica en la instalación). Con Pillow se
#     confirma el formato real; sin Pillow se usa un parser RIFF propio que
#     lee exactamente lo mismo que lee la app; si nada funciona, se pide
#     instalar Pillow en lugar de aprobar un icono sin mirar.
#
# El ZIP es determinista por construcción: orden fijo de entradas
# (manifest.json, icono, css, js), fecha fija (2026-01-01 00:00:00) en cada
# entrada, create_system Unix constante, permisos 0o644 y deflate nivel 9.
# Misma fuente -> mismos bytes: recompilar sin cambios no invalida el sha256
# que publica el índice.
#
# --publish corre después de construir los dos comandos del repo
# (build_index.mjs + sign_index.mjs) desde la raíz; sin --publish imprime el
# flujo manual de 3 comandos para que el maintainer lo copie y pegue.
#
# Uso: python3 tools/plugins/build_plugin.py <dir-fuente-plugin> [--publish]
# Sale 0 si el ZIP quedó construido (y publicado con --publish), 2 ante
# cualquier rechazo de validación o error de uso.

import difflib
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile

# Pillow es opcional a propósito (ver _validar_icono y _dimensiones_webp).
try:
    from PIL import Image
except ImportError:
    Image = None

USO = ("Uso: python3 tools/plugins/build_plugin.py <dir-fuente-plugin> "
       "[--publish]")

# Este script vive en <repo>/tools/plugins/, así que la raíz del repo son
# tres niveles arriba del archivo, NO del cwd: se puede llamar desde cualquier
# directorio y el ZIP siempre cae en el repo correcto.
RAIZ = os.path.dirname(os.path.dirname(os.path.dirname(
    os.path.abspath(__file__))))

NOMBRE_MANIFEST = "manifest.json"
TOPE_ZIP = 512 * 1024        # §7.4: el mismo tope duro que PluginInstaller
TOPE_ICONO_LADO = 512        # §7.4: cap de 512 px por lado
FECHA_FIJA = (2026, 1, 1, 0, 0, 0)  # timestamp constante de cada entrada

# La misma regex del parser de la app; con fullmatch porque el $ de Python
# tolera un salto de línea final y matches() de Kotlin no.
ID_REGEX = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*$")
TIPOS = ("manga", "anime")
MODOS_CHECKER = ("json", "rss", "dom")

# Claves de nivel superior que acepta el formato §7.2; todo lo demás es un
# typo y se rechaza con sugerencia de cercanía.
CLAVES_VALIDAS = frozenset((
    "id", "name", "version", "type", "baseUrl", "matches", "icon",
    "lang", "thirdPartyCookies", "userAgent", "searchUrl", "block",
    "css", "js", "detail", "checker", "reader", "video", "prerenderNext",
))

# Los dos comandos que --publish corre desde la raíz del repo (los mismos
# del maintainer workflow de tools/repo/README.md).
COMANDOS_PUBLICAR = (
    ("node", "tools/repo/build_index.mjs"),
    ("node", "tools/repo/sign_index.mjs"),
)


class ErrorPlugin(Exception):
    """Rechazo del constructor (exit 2). El mensaje ya viene formateado en
    español y nombrando el campo exacto del manifest."""


def _tipo_json(valor):
    """Nombre del tipo JSON de un valor, para que el mensaje de error diga
    qué llegó de verdad y no un nombre de tipo de Python que confunde."""
    if valor is None:
        return "null"
    if isinstance(valor, bool):
        return "booleano"
    if isinstance(valor, int):
        return "entero"
    if isinstance(valor, float):
        return "número decimal"
    if isinstance(valor, str):
        return "cadena"
    if isinstance(valor, list):
        return "lista"
    if isinstance(valor, dict):
        return "objeto"
    return type(valor).__name__


# --------------------------------------------------------------------------
# Validación de los campos requeridos (espejo de PluginManifestParser.kt)
# --------------------------------------------------------------------------

def _validar_claves(manifest):
    """Las claves de nivel superior deben ser exactamente las del formato
    §7.2. Con difflib se sugiere la más parecida: 'typo' casi siempre quiso
    decir otra cosa y el autor lo corrige en el acto."""
    for clave in manifest:
        if clave in CLAVES_VALIDAS:
            continue
        cercanas = difflib.get_close_matches(clave, sorted(CLAVES_VALIDAS),
                                             n=1, cutoff=0.6)
        sugerencia = " (¿quiso decir '%s'?)" % cercanas[0] if cercanas else ""
        raise ErrorPlugin(
            "clave de nivel superior desconocida '%s'%s — el formato §7.2 "
            "fija las claves exactas y un typo no puede entrar al repo como "
            "feature silenciosa" % (clave, sugerencia))


def _validar_id(manifest):
    if "id" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'id'")
    id_ = manifest["id"]
    if not isinstance(id_, str) or not ID_REGEX.fullmatch(id_):
        raise ErrorPlugin(
            "campo 'id': %r no cumple ^[A-Za-z0-9][A-Za-z0-9._-]*$ "
            "(debe arrancar con alfanumérico y seguir con letras, dígitos, "
            "'.', '_' o '-'; la misma regex que PluginManifestParser)" % (id_,))
    return id_


def _validar_nombre(manifest):
    if "name" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'name'")
    nombre = manifest["name"]
    if not isinstance(nombre, str) or not nombre.strip():
        raise ErrorPlugin("campo 'name': debe ser una cadena no vacía "
                          "(se recibió %s: %r)"
                          % (_tipo_json(nombre), nombre))
    return nombre


def _validar_version(manifest):
    if "version" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'version'")
    version = manifest["version"]
    # bool es subclase de int en Python: true NO es una versión. El parser
    # de la app tampoco coerciona: exige un Int de JSON (ni "4" ni 4.5).
    if isinstance(version, bool) or not isinstance(version, int):
        raise ErrorPlugin("campo 'version': debe ser un entero JSON >= 1, "
                          "sin comillas ni decimales (se recibió %s: %r)"
                          % (_tipo_json(version), version))
    if version < 1:
        raise ErrorPlugin("campo 'version': debe ser >= 1 (se recibió %d)"
                          % version)
    return version


def _validar_tipo(manifest):
    if "type" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'type'")
    tipo = manifest["type"]
    if tipo not in TIPOS:
        raise ErrorPlugin("campo 'type': debe ser 'manga' o 'anime' "
                          "(se recibió %r)" % (tipo,))
    return tipo


def _validar_baseurl(manifest):
    if "baseUrl" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'baseUrl'")
    base = manifest["baseUrl"]
    if not isinstance(base, str) or not base.strip():
        raise ErrorPlugin("campo 'baseUrl': debe ser una cadena no vacía "
                          "(se recibió %s: %r)" % (_tipo_json(base), base))
    if not base.startswith("https://"):
        raise ErrorPlugin("campo 'baseUrl': debe ser https (se recibió '%s')"
                          % base)
    return base


def _validar_matches(manifest):
    if "matches" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'matches'")
    crudo = manifest["matches"]
    if not isinstance(crudo, list) or not crudo:
        raise ErrorPlugin("campo 'matches': debe ser una lista no vacía "
                          "(se recibió %s)" % _tipo_json(crudo))
    for entrada in crudo:
        if not isinstance(entrada, str):
            raise ErrorPlugin("campo 'matches': cada entrada debe ser una "
                              "cadena (se recibió %s: %r)"
                              % (_tipo_json(entrada), entrada))
        if not entrada.startswith("https://"):
            raise ErrorPlugin("campo 'matches': la entrada '%s' no es https "
                              "(§7.4: matches es la whitelist del bridge y "
                              "es https solamente)" % entrada)
    return crudo


def _nombre_simple(campo, valor):
    """Nombre de archivo plano: sin directorios, sin '.' ni '..'. El ZIP es
    plano (§7.1) y una referencia con ruta solo puede ser un error."""
    if not isinstance(valor, str) or not valor:
        raise ErrorPlugin("campo '%s': debe ser un nombre de archivo no "
                          "vacío (se recibió %s: %r)"
                          % (campo, _tipo_json(valor), valor))
    if (valor in (".", "..") or "/" in valor or "\\" in valor
            or os.sep in valor or (os.altsep and os.altsep in valor)):
        raise ErrorPlugin("campo '%s': '%s' debe ser un nombre de archivo "
                          "simple, sin rutas ni separadores" % (campo, valor))
    if valor == NOMBRE_MANIFEST:
        raise ErrorPlugin("campo '%s': '%s' es el nombre del manifest y no "
                          "puede reutilizarse" % (campo, valor))
    return valor


def _archivo_existente(dir_fuente, campo, nombre):
    ruta = os.path.join(dir_fuente, nombre)
    if not os.path.isfile(ruta):
        raise ErrorPlugin("campo '%s': el archivo '%s' no existe en %s"
                          % (campo, nombre, dir_fuente))
    return ruta


# --------------------------------------------------------------------------
# Validación de los opcionales (tipo estricto, contenido del sitio no)
# --------------------------------------------------------------------------

def _validar_opcionales(manifest, dir_fuente, avisos):
    """Valida los campos opcionales por tipo y devuelve los archivos extra
    referenciados (css, js) en orden fijo. Cada if toca una sola clave: el
    error nombra el campo exacto que salió mal."""
    referenciados = []

    if "lang" in manifest and not isinstance(manifest["lang"], str):
        raise ErrorPlugin("campo 'lang': debe ser una cadena (se recibió %s)"
                          % _tipo_json(manifest["lang"]))

    if "thirdPartyCookies" in manifest and not isinstance(
            manifest["thirdPartyCookies"], bool):
        raise ErrorPlugin("campo 'thirdPartyCookies': debe ser booleano "
                          "(se recibió %s)"
                          % _tipo_json(manifest["thirdPartyCookies"]))

    if "userAgent" in manifest:
        ua = manifest["userAgent"]
        if ua is not None and not isinstance(ua, str):
            raise ErrorPlugin("campo 'userAgent': debe ser una cadena o null "
                              "(se recibió %s)" % _tipo_json(ua))

    if "searchUrl" in manifest:
        url = manifest["searchUrl"]
        if not isinstance(url, str):
            raise ErrorPlugin("campo 'searchUrl': debe ser una cadena "
                              "(se recibió %s)" % _tipo_json(url))
        if "%s" not in url:
            # aviso, no error: la app tolera la plantilla sin %s pero el
            # buscador nativo no tendrá dónde poner la consulta del usuario
            avisos.append("campo 'searchUrl': no contiene '%s'; el buscador "
                          "nativo no sabrá dónde sustituir la consulta")

    if "block" in manifest:
        crudo = manifest["block"]
        if not isinstance(crudo, list) or any(
                not isinstance(x, str) for x in crudo):
            raise ErrorPlugin("campo 'block': debe ser una lista de cadenas "
                              "(se recibió %s)" % _tipo_json(crudo))

    for campo in ("css", "js"):
        if campo in manifest:
            nombre = _nombre_simple(campo, manifest[campo])
            _archivo_existente(dir_fuente, campo, nombre)
            referenciados.append((campo, nombre))

    if "detail" in manifest:
        _validar_detail(manifest["detail"])
    if "checker" in manifest:
        _validar_checker(manifest["checker"])
    if "reader" in manifest:
        _validar_reader(manifest["reader"])
    if "video" in manifest:
        _validar_video(manifest["video"])

    if "prerenderNext" in manifest and not isinstance(
            manifest["prerenderNext"], str):
        raise ErrorPlugin("campo 'prerenderNext': debe ser una cadena "
                          "(se recibió %s)"
                          % _tipo_json(manifest["prerenderNext"]))

    return referenciados


def _validar_detail(detail):
    if not isinstance(detail, dict):
        raise ErrorPlugin("campo 'detail': debe ser un objeto (se recibió %s)"
                          % _tipo_json(detail))
    if "urlPattern" not in detail:
        raise ErrorPlugin("campo 'detail.urlPattern': falta (es lo que "
                          "decide si una URL es página de detalle)")
    patron = detail["urlPattern"]
    if not isinstance(patron, str) or not patron:
        raise ErrorPlugin("campo 'detail.urlPattern': debe ser una cadena no "
                          "vacía (se recibió %s: %r)"
                          % (_tipo_json(patron), patron))
    try:
        # SOLO un chequeo de sintaxis, y en el dialecto de PYTHON: la app lo
        # ejecuta con new RegExp(...) de JavaScript, que es otro dialecto.
        # Compilar acá no garantiza que compile allá; es una red para typos.
        re.compile(patron)
    except re.error as err:
        raise ErrorPlugin("campo 'detail.urlPattern': %r no compila ni como "
                          "regex de Python (%s) — y ojo: la app lo ejecuta "
                          "como regex de JavaScript" % (patron, err))


def _validar_checker(checker):
    if not isinstance(checker, dict):
        raise ErrorPlugin("campo 'checker': debe ser un objeto (se recibió %s)"
                          % _tipo_json(checker))
    if "mode" not in checker:
        raise ErrorPlugin("campo 'checker.mode': falta (json|rss|dom, el "
                          "motor que usa CheckerConfig en la app)")
    modo = checker["mode"]
    if modo not in MODOS_CHECKER:
        raise ErrorPlugin("campo 'checker.mode': debe ser json, rss o dom "
                          "(se recibió %r)" % (modo,))


def _validar_reader(reader):
    if not isinstance(reader, dict):
        raise ErrorPlugin("campo 'reader': debe ser un objeto (se recibió %s)"
                          % _tipo_json(reader))
    if "images" not in reader:
        raise ErrorPlugin("campo 'reader.images': falta (el selector de las "
                          "<img> de página)")
    imagenes = reader["images"]
    # ReaderRules.fromJson trata un images vacío como "sin reader": llegar
    # al repo con eso es un typo perdido, no una decisión del autor.
    if not isinstance(imagenes, str) or not imagenes.strip():
        raise ErrorPlugin("campo 'reader.images': debe ser una cadena no "
                          "vacía (se recibió %s: %r)"
                          % (_tipo_json(imagenes), imagenes))
    for sub in ("lazyAttr", "next"):
        if sub in reader and not isinstance(reader[sub], str):
            raise ErrorPlugin("campo 'reader.%s': debe ser una cadena (se "
                              "recibió %s)" % (sub, _tipo_json(reader[sub])))


def _validar_video(video):
    if not isinstance(video, dict):
        raise ErrorPlugin("campo 'video': debe ser un objeto (se recibió %s)"
                          % _tipo_json(video))
    if "sniff" not in video:
        raise ErrorPlugin("campo 'video.sniff': falta (los patrones que "
                          "disparan el player nativo)")
    crudo = video["sniff"]
    # el dispatcher exige sniff.length: una lista vacía es una capa muerta,
    # mejor atraparla acá que publicar un plugin con video que no va a andar
    if (not isinstance(crudo, list) or not crudo
            or any(not isinstance(x, str) for x in crudo)):
        raise ErrorPlugin("campo 'video.sniff': debe ser una lista no vacía "
                          "de cadenas (se recibió %s: %r)"
                          % (_tipo_json(crudo), crudo))
    if "referer" in video:
        referer = video["referer"]
        if not isinstance(referer, str) or not referer.startswith("https://"):
            raise ErrorPlugin("campo 'video.referer': debe ser una cadena "
                              "https (se recibió %r)" % (referer,))


# --------------------------------------------------------------------------
# Icono: WebP legible y <= 512 px por lado
# --------------------------------------------------------------------------

def _le16(datos, pos):
    return datos[pos] | (datos[pos + 1] << 8)


def _le24(datos, pos):
    return _le16(datos, pos) | (datos[pos + 2] << 16)


def _dimensiones_webp(datos):
    """Puerto 1:1 de WebpDimensions.kt (lo mismo que lee la app al
    instalar): contenedor RIFF + chunks VP8X / 'VP8 ' / VP8L, sin decodificar
    píxeles. Devuelve (ancho, alto) o None si no es un WebP legible."""
    if len(datos) < 16:
        return None
    if datos[0:4] != b"RIFF" or datos[8:12] != b"WEBP":
        return None
    pos = 12
    while pos + 8 <= len(datos):
        trozo = datos[pos:pos + 4]
        tam = int.from_bytes(datos[pos + 4:pos + 8], "little")
        if tam < 0 or pos + 8 + tam > len(datos):
            return None
        carga = pos + 8
        if trozo == b"VP8X":
            # canvas: ancho-1 y alto-1 en 24 bits little-endian, en los
            # offsets de archivo 24 y 27 (flags 20-23)
            if len(datos) < carga + 10:
                return None
            return _le24(datos, carga + 4) + 1, _le24(datos, carga + 7) + 1
        if trozo == b"VP8 ":
            # código de sincronía del keyframe 0x9d 0x01 0x2a y después
            # ancho y alto en 16 bits LE (14 bits útiles), offsets 26 y 28
            if len(datos) < carga + 10:
                return None
            if (datos[carga + 3], datos[carga + 4],
                    datos[carga + 5]) != (0x9D, 0x01, 0x2A):
                return None
            return (_le16(datos, carga + 6) & 0x3FFF,
                    _le16(datos, carga + 8) & 0x3FFF)
        if trozo == b"VP8L":
            # firma 0x2f y luego ancho/alto de 14 bits empaquetados en los
            # 4 bytes que siguen
            if len(datos) < carga + 5 or datos[carga] != 0x2F:
                return None
            b1, b2, b3, b4 = datos[carga + 1:carga + 5]
            ancho = (b1 | ((b2 & 0x3F) << 8)) + 1
            alto = (((b2 >> 6) & 0x03) | (b3 << 2)
                    | ((b4 & 0x0F) << 10)) + 1
            return ancho, alto
        # chunk desconocido (ANIM, EXIF, ICCP, ALPH...): se salta con su
        # padding a byte par y se sigue buscando los de dimensiones
        pos += 8 + tam + (tam & 1)
    return None


def _validar_icono(ruta):
    """Devuelve (ancho, alto) o rechaza con el campo 'icon' en el mensaje.
    Con Pillow se confirma el formato real de la imagen; sin Pillow se usa
    el parser RIFF de arriba (el mismo criterio que la app en la
    instalación); si ninguno de los dos caminos funciona, se pide Pillow en
    vez de aprobar un icono sin mirar."""
    if Image is not None:
        try:
            with Image.open(ruta) as imagen:
                if imagen.format != "WEBP":
                    raise ErrorPlugin(
                        "campo 'icon': '%s' no es un WebP (Pillow lo "
                        "identifica como %s)"
                        % (os.path.basename(ruta), imagen.format))
                ancho, alto = imagen.size
        except ErrorPlugin:
            raise
        except Exception as err:
            raise ErrorPlugin("campo 'icon': '%s' no se puede abrir como "
                              "imagen (%s)"
                              % (os.path.basename(ruta), err))
    else:
        with open(ruta, "rb") as fh:
            datos = fh.read()
        medidas = _dimensiones_webp(datos)
        if medidas is None:
            raise ErrorPlugin(
                "campo 'icon': '%s' no es un WebP legible para el parser "
                "RIFF y no hay Pillow para confirmarlo; instale Pillow "
                "(pip install Pillow) o use un icono WebP real"
                % os.path.basename(ruta))
        ancho, alto = medidas
    if ancho > TOPE_ICONO_LADO or alto > TOPE_ICONO_LADO:
        raise ErrorPlugin("campo 'icon': el icono mide %dx%d y el tope es "
                          "%d px por lado (§7.4)"
                          % (ancho, alto, TOPE_ICONO_LADO))
    return ancho, alto


# --------------------------------------------------------------------------
# Construcción determinista del ZIP
# --------------------------------------------------------------------------

def _construir_zip(archivos):
    """Arma el ZIP en memoria y lo devuelve como bytes. Determinista:
    orden fijo de entradas, fecha fija (2026-01-01 00:00:00), create_system
    Unix constante (no depende de dónde se corre), permisos 0o644 y deflate
    nivel 9. Misma fuente -> mismos bytes."""
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as zf:
        for nombre, ruta in archivos:
            info = zipfile.ZipInfo(nombre, date_time=FECHA_FIJA)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3              # Unix, fijo
            info.external_attr = 0o644 << 16    # archivo regular, permisos fijos
            with open(ruta, "rb") as fh:
                zf.writestr(info, fh.read(), compresslevel=9)
    return buffer.getvalue()


def _validar(manifest, dir_fuente):
    """Validación completa del manifest + archivos referenciados. Devuelve
    (id, version, medidas_icono, archivos, avisos) o lanza ErrorPlugin
    nombrando el campo exacto. `archivos` viene en el orden fijo del ZIP:
    manifest.json primero, icono segundo, css y js después."""
    _validar_claves(manifest)
    id_ = _validar_id(manifest)
    _validar_nombre(manifest)
    version = _validar_version(manifest)
    _validar_tipo(manifest)
    _validar_baseurl(manifest)
    _validar_matches(manifest)

    if "icon" not in manifest:
        raise ErrorPlugin("falta el campo obligatorio 'icon'")
    icono = _nombre_simple("icon", manifest["icon"])
    ruta_icono = _archivo_existente(dir_fuente, "icon", icono)
    medidas = _validar_icono(ruta_icono)

    avisos = []
    referenciados = _validar_opcionales(manifest, dir_fuente, avisos)

    archivos = [(NOMBRE_MANIFEST,
                 os.path.join(dir_fuente, NOMBRE_MANIFEST))]
    nombres = {NOMBRE_MANIFEST, icono}
    for campo, nombre in referenciados:
        if nombre in nombres:
            raise ErrorPlugin("campo '%s': '%s' ya estaba referenciado y el "
                              "ZIP no puede llevar la misma entrada dos "
                              "veces" % (campo, nombre))
        nombres.add(nombre)
        archivos.append((nombre, os.path.join(dir_fuente, nombre)))
    # el icono va inmediatamente después del manifest: así lo pide el
    # empaquetado y así lo lee primero quien verifique a mano
    archivos.insert(1, (icono, ruta_icono))
    return id_, version, medidas, archivos, avisos


# --------------------------------------------------------------------------
# Publicación (--publish) y flujo manual
# --------------------------------------------------------------------------

def _publicar():
    """Corre build_index.mjs y sign_index.mjs desde la raíz del repo, como
    en el maintainer workflow de tools/repo/README.md. Se revisa antes lo
    que el maintainer necesita (node en el PATH, private.pem presente) para
    fallar con un mensaje claro y no con un stack del subprocess."""
    if shutil.which("node") is None:
        print("Error: --publish necesita 'node' en el PATH (build_index.mjs "
              "y sign_index.mjs son scripts de Node) y no se encontró",
              file=sys.stderr)
        return 2
    if not os.path.isfile(os.path.join(RAIZ, "tools", "repo",
                                        "private.pem")):
        print("Error: --publish necesita tools/repo/private.pem para firmar "
              "el índice; está en .gitignore y se genera una única vez con "
              "'node tools/repo/gen_keys.mjs' en la máquina del maintainer "
              "(perderlo obliga a reanclar la clave pública dentro de la "
              "app)", file=sys.stderr)
        return 2
    for comando in COMANDOS_PUBLICAR:
        try:
            resultado = subprocess.run(list(comando), cwd=RAIZ)
        except OSError as err:
            print("Error: no se pudo correr '%s' (%s)"
                  % (" ".join(comando), err), file=sys.stderr)
            return 2
        if resultado.returncode != 0:
            print("Error: falló '%s' (código %d); revise su salida arriba"
                  % (" ".join(comando), resultado.returncode), file=sys.stderr)
            return 2
    print("Índice reconstruido y firmado: repo/index.json + repo/index.json.sig")
    return 0


def _flujo_manual(dir_argumento, ruta_zip):
    """Sin --publish el ZIP queda en repo/plugins/ pero el índice no se
    toca. Se imprime el flujo manual exacto de 3 comandos (el mismo que
    --publish corre solo), desde la raíz del repo."""
    print()
    print("Publicación pendiente: sin --publish no se reconstruye el índice.")
    print("Flujo manual exacto (desde la raíz del repo %s):" % RAIZ)
    print("  1) python3 tools/plugins/build_plugin.py %s   # ya está hecho: %s"
          % (dir_argumento, ruta_zip))
    print("  2) node tools/repo/build_index.mjs")
    print("  3) node tools/repo/sign_index.mjs")


# --------------------------------------------------------------------------
# main
# --------------------------------------------------------------------------

def main(argv):
    for flujo in (sys.stdout, sys.stderr):
        if hasattr(flujo, "reconfigure"):
            # por si el CI corre con locale C: preferimos una tilde mal
            # pintada a un crash de UnicodeEncodeError
            flujo.reconfigure(encoding="utf-8", errors="replace")

    if "-h" in argv[1:] or "--help" in argv[1:]:
        print(USO)
        return 0

    publicar = "--publish" in argv[1:]
    resto = [a for a in argv[1:] if a != "--publish"]
    if len(resto) != 1 or resto[0].startswith("-"):
        print(USO, file=sys.stderr)
        return 2
    dir_argumento = resto[0]
    dir_fuente = os.path.abspath(dir_argumento)

    if not os.path.isdir(dir_fuente):
        print("Error: no es un directorio: %s" % dir_fuente, file=sys.stderr)
        return 2
    ruta_manifest = os.path.join(dir_fuente, NOMBRE_MANIFEST)
    if not os.path.isfile(ruta_manifest):
        print("Error: falta %s en %s" % (NOMBRE_MANIFEST, dir_fuente),
              file=sys.stderr)
        return 2
    try:
        with open(ruta_manifest, "r", encoding="utf-8") as fh:
            manifest = json.load(fh)
    except (ValueError, OSError) as err:
        print("Error: %s no es un JSON legible (%s)" % (NOMBRE_MANIFEST, err),
              file=sys.stderr)
        return 2
    if not isinstance(manifest, dict):
        print("Error: %s debe contener un objeto JSON (se recibió %s)"
              % (NOMBRE_MANIFEST, _tipo_json(manifest)), file=sys.stderr)
        return 2

    try:
        id_, version, medidas, archivos, avisos = _validar(manifest,
                                                           dir_fuente)
    except ErrorPlugin as err:
        print("Error: %s" % err, file=sys.stderr)
        return 2
    for aviso in avisos:
        print("Aviso: %s" % aviso, file=sys.stderr)

    datos = _construir_zip(archivos)
    if len(datos) > TOPE_ZIP:
        print("Error: el ZIP mide %d bytes y el tope es %d (§7.4); achique "
              "los assets" % (len(datos), TOPE_ZIP), file=sys.stderr)
        return 2

    directorio = os.path.join(RAIZ, "repo", "plugins")
    os.makedirs(directorio, exist_ok=True)
    destino = os.path.join(directorio, "%s-%d.zip" % (id_, version))
    existia = os.path.exists(destino)

    # escritura atómica (temporal + replace): nunca queda un ZIP a medias
    # en repo/plugins si algo revienta a mitad de camino
    temporal = os.path.join(directorio, ".%s.tmp" % os.path.basename(destino))
    try:
        with open(temporal, "wb") as fh:
            fh.write(datos)
        os.replace(temporal, destino)
    except OSError as err:
        if os.path.exists(temporal):
            os.unlink(temporal)
        print("Error: no se pudo escribir %s (%s)" % (destino, err),
              file=sys.stderr)
        return 2

    # autoverificación: releer lo escrito y comprobar el orden de entradas
    # antes de declarar éxito; el ZIP es chico, cuesta nada
    with zipfile.ZipFile(destino) as zf:
        nombres = zf.namelist()
    if nombres != [nombre for nombre, _ in archivos]:
        print("Error: la autoverificación falló: el orden de entradas del "
              "ZIP (%r) no es el esperado (%r)"
              % (nombres, [nombre for nombre, _ in archivos]),
              file=sys.stderr)
        return 2

    print("ZIP: %s" % destino)
    print("Tamaño: %d bytes (%.1f KB de %d KB de tope)"
          % (len(datos), len(datos) / 1024.0, TOPE_ZIP // 1024))
    print("Entradas: %s" % ", ".join(nombres))
    print("Icono: %dx%d px" % medidas)
    print("sha256: %s" % hashlib.sha256(datos).hexdigest())
    if existia:
        print("Nota: ya existía un ZIP con ese nombre y se reemplazó (con la "
              "misma fuente los bytes son idénticos: el build es "
              "determinista)")

    # archivos del directorio fuente que no entran al ZIP: mejor avisarlo,
    # un icono viejo o un css sin referenciar suele ser un descuido
    empaquetados = set(nombres)
    ignorados = [f for f in sorted(os.listdir(dir_fuente))
                 if f not in empaquetados]
    if ignorados:
        print("Aviso: entradas de %s que NO se empaquetan (el ZIP lleva el "
              "manifest y los archivos referenciados, nada más): %s"
              % (dir_fuente, ", ".join(ignorados)), file=sys.stderr)

    if publicar:
        return _publicar()
    _flujo_manual(dir_argumento, destino)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
