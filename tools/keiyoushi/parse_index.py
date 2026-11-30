#!/usr/bin/env python3
# Catálogo de sitios desde el índice de Keiyoushi (issue #24).
#
# Las extensiones de Keiyoushi (fork de Tachiyomi) NO son plugins de Komorebi:
# son APKs, y un APK es código compilado, justo lo que la spec §7 prohíbe
# ejecutar. Lo que sí aportan es la mejor lista pública de sitios de manga y
# anime que existe: cada extensión declara sus fuentes (id, nombre, idioma y
# baseUrl). Este script convierte ese índice protobuf en `catalog.json`, el
# catálogo de sitios del que los autores de plugins eligen a qué sitio le
# escriben un plugin real para probar el formato con casos del mundo real.
#
# El índice es entrada de confianza (lo publica Keiyoushi), pero se parsea de
# forma defensiva: una entrada malformada se descarta con un contador y no
# tumba la ejecución. Del catálogo salen solo metadatos de sitios; nada de
# contenido y nada de URLs de APKs.
#
# Uso: python3 tools/keiyoushi/parse_index.py <index.pb> [--out catalog.json]

import gzip
import hashlib
import json
import os
import sys
import zlib
from collections import Counter

USO = "Uso: python3 tools/keiyoushi/parse_index.py <index.pb> [--out catalog.json]"

# Esquema del índice, obtenido por ingeniería inversa por el lead (confiar en
# él). Los campos que no son metadato de sitio (banner, icon, apkUrl, iconUrl,
# extraUrl) se parsean igual — el esquema se respeta entero y queda
# documentado — pero no salen al catálogo: este JSON sirve para elegir sitios.
#
#   Index:      1 repo (str)  2 name (str)  3 commit (str)  4 banner (str)
#               5 icon (str)  101 contenedor { 1 Extension (repetido) }
#               (el 101 resultó ser un mensaje envoltorio, no la lista
#                directa: campo 1 repetido adentro. Se descubrió verificando
#                contra el índice real; el resto del esquema coincide tal cual)
#   Extension:  1 name (str)  2 pkg (str)  3 Assets  4 ? (str, "field4")
#               5 ? (varint, "field5")  6 versionName (str)
#               7 ? (varint, "field7")  8 Source (repetido)
#   Assets:     1 apkUrl (str)  2 iconUrl (str)  501 ? (str, "extraUrl")
#   Source:     1 id (varint int64)  2 name (str)  3 lang (str)  4 baseUrl (str)


class LectorWire:
    """Lector mínimo del wire format de protobuf, al estilo del que usa
    Tachiyomi: varints y campos length-delimited, nada más. Es a mano a
    propósito — el esquema es chico y conocido, y así el script corre con
    Python estándar en cualquier máquina sin instalar nada. Ante bytes
    rotos lanza ValueError y decide quien llama qué hacer con la entrada.
    """

    def __init__(self, datos, fin=None):
        self.datos = datos
        self.pos = 0
        self.fin = len(datos) if fin is None else fin

    def al_final(self):
        return self.pos >= self.fin

    def varint(self):
        valor = 0
        desplazamiento = 0
        while True:
            if self.pos >= self.fin:
                raise ValueError("varint truncado")
            byte = self.datos[self.pos]
            self.pos += 1
            valor |= (byte & 0x7F) << desplazamiento
            if not byte & 0x80:
                return valor
            desplazamiento += 7
            if desplazamiento >= 70:
                # un int64 son 10 bytes de varint, como mucho
                raise ValueError("varint de más de 10 bytes")

    def tag(self):
        """Un tag es (número de campo << 3) | tipo wire."""
        tag = self.varint()
        campo = tag >> 3
        if campo == 0:
            raise ValueError("campo 0, inválido en protobuf")
        return campo, tag & 7

    def exigir(self, campo, tipo, esperado):
        """Los campos conocidos deben venir con el tipo wire del esquema; si
        no, los bytes no son lo que pensábamos y la entrada se descarta."""
        if tipo != esperado:
            raise ValueError("campo %d con tipo wire %d, se esperaba %d"
                             % (campo, tipo, esperado))

    def trozo(self):
        """Un campo length-delimited: los bytes crudos del valor."""
        n = self.varint()
        if self.pos + n > self.fin:
            raise ValueError("campo length-delimited truncado")
        trozo = self.datos[self.pos:self.pos + n]
        self.pos += n
        return trozo

    def cadena(self):
        # errors="replace": UTF-8 roto no tumba el catálogo, se ve el carácter
        # de reemplazo en la entrada y ya.
        return self.trozo().decode("utf-8", "replace")

    def saltar(self, tipo):
        """Salta el valor de un campo desconocido según su tipo wire."""
        if tipo == 0:
            self.varint()
        elif tipo == 1:
            self._avanzar(8)
        elif tipo == 2:
            self.trozo()
        elif tipo == 5:
            self._avanzar(4)
        else:
            # los grupos (3 y 4) están obsoletos y no aparecen en este índice
            raise ValueError("tipo wire desconocido: %d" % tipo)

    def _avanzar(self, n):
        if self.pos + n > self.fin:
            raise ValueError("campo de tamaño fijo truncado")
        self.pos += n


def _a_int64(valor):
    """Un varint no tiene signo, pero los ids de fuente son int64: si el
    resultado no cabe en 63 bits, protobuf quería decir un negativo
    (complemento a dos)."""
    valor &= (1 << 64) - 1
    return valor - (1 << 64) if valor >= (1 << 63) else valor


def _parse_assets(crudo):
    """Assets (campo 3 de Extension). No sale al catálogo — una URL de APK
    no es metadato de sitio — pero se parsea para que el esquema quede
    completo y cualquier campo raro quede capturado, no tragado."""
    lector = LectorWire(crudo)
    valores = {"apkUrl": "", "iconUrl": "", "extraUrl": ""}
    while not lector.al_final():
        campo, tipo = lector.tag()
        if campo == 1:
            lector.exigir(campo, tipo, 2)
            valores["apkUrl"] = lector.cadena()
        elif campo == 2:
            lector.exigir(campo, tipo, 2)
            valores["iconUrl"] = lector.cadena()
        elif campo == 501:
            lector.exigir(campo, tipo, 2)
            valores["extraUrl"] = lector.cadena()
        else:
            lector.saltar(tipo)
    return valores


def _parse_fuente(crudo):
    """Source: 1 id (varint int64), 2 name, 3 lang, 4 baseUrl."""
    lector = LectorWire(crudo)
    fuente = {"id": 0, "name": "", "lang": "", "baseUrl": ""}
    while not lector.al_final():
        campo, tipo = lector.tag()
        if campo == 1:
            lector.exigir(campo, tipo, 0)
            fuente["id"] = _a_int64(lector.varint())
        elif campo == 2:
            lector.exigir(campo, tipo, 2)
            fuente["name"] = lector.cadena()
        elif campo == 3:
            lector.exigir(campo, tipo, 2)
            fuente["lang"] = lector.cadena()
        elif campo == 4:
            lector.exigir(campo, tipo, 2)
            fuente["baseUrl"] = lector.cadena()
        else:
            lector.saltar(tipo)
    return fuente


def _parse_extension(crudo, descartes):
    """Extension. Los campos 4, 5 y 7 no sabemos aún qué son (ingeniería
    inversa del lead); se capturan tal cual para no perder información."""
    lector = LectorWire(crudo)
    ext = {
        "name": "", "pkg": "", "assets": None, "field4": "", "field5": 0,
        "versionName": "", "field7": 0, "sources": [],
    }
    while not lector.al_final():
        campo, tipo = lector.tag()
        if campo == 1:
            lector.exigir(campo, tipo, 2)
            ext["name"] = lector.cadena()
        elif campo == 2:
            lector.exigir(campo, tipo, 2)
            ext["pkg"] = lector.cadena()
        elif campo == 3:
            lector.exigir(campo, tipo, 2)
            ext["assets"] = _parse_assets(lector.trozo())
        elif campo == 4:
            lector.exigir(campo, tipo, 2)
            ext["field4"] = lector.cadena()
        elif campo == 5:
            lector.exigir(campo, tipo, 0)
            ext["field5"] = lector.varint()
        elif campo == 6:
            lector.exigir(campo, tipo, 2)
            ext["versionName"] = lector.cadena()
        elif campo == 7:
            lector.exigir(campo, tipo, 0)
            ext["field7"] = lector.varint()
        elif campo == 8:
            lector.exigir(campo, tipo, 2)
            crudo_fuente = lector.trozo()
            try:
                ext["sources"].append(_parse_fuente(crudo_fuente))
            except ValueError:
                # una fuente rota no tumba la extensión entera
                descartes["fuentes_malformadas"] += 1
        else:
            lector.saltar(tipo)
    return ext


def _parse_lote_extensiones(crudo, indice, descartes):
    """El campo 101 del índice es un mensaje envoltorio: su campo 1 repetido
    trae cada Extension, una tras otra. Se anda aparte para que una extensión
    corrupta no desincronice el resto del lote."""
    lector = LectorWire(crudo)
    while not lector.al_final():
        campo, tipo = lector.tag()
        if campo == 1:
            lector.exigir(campo, tipo, 2)
            crudo_ext = lector.trozo()
            try:
                indice["extensions"].append(_parse_extension(crudo_ext, descartes))
            except ValueError:
                # entrada rota: se cuenta y se sigue; el catálogo no puede
                # depender de que todo el índice esté bien
                descartes["extensiones_malformadas"] += 1
        else:
            lector.saltar(tipo)


def parse_indice(datos):
    """Recorre el mensaje Index y devuelve (indice, descartes). Cada mensaje
    se parsea aparte sobre su rebanada de bytes, así una entrada corrupta no
    desincroniza el resto del índice."""
    lector = LectorWire(datos)
    indice = {"repo": "", "name": "", "commit": "", "banner": "", "icon": "",
              "extensions": []}
    descartes = {"extensiones_malformadas": 0, "fuentes_malformadas": 0,
                 "sin_baseurl": 0, "duplicadas": 0}
    while not lector.al_final():
        campo, tipo = lector.tag()
        if campo == 101:
            lector.exigir(campo, tipo, 2)
            _parse_lote_extensiones(lector.trozo(), indice, descartes)
        elif campo == 1:
            lector.exigir(campo, tipo, 2)
            indice["repo"] = lector.cadena()
        elif campo == 2:
            lector.exigir(campo, tipo, 2)
            indice["name"] = lector.cadena()
        elif campo == 3:
            lector.exigir(campo, tipo, 2)
            indice["commit"] = lector.cadena()
        elif campo == 4:
            lector.exigir(campo, tipo, 2)
            indice["banner"] = lector.cadena()
        elif campo == 5:
            lector.exigir(campo, tipo, 2)
            indice["icon"] = lector.cadena()
        else:
            lector.saltar(tipo)
    return indice, descartes


def construir_catalogo(indice, sha256_hex, descartes):
    """Aplica las reglas del catálogo: deduplicar extensiones por pkg (gana
    la primera), tirar fuentes sin baseUrl, ordenar por pkg e id, y fijar
    las claves del JSON. El sha256 del archivo de entrada va dentro para que
    se sepa de qué snapshot exacto salió el catálogo commiteado — el índice
    de Keiyoushi cambia con cada commit de ellos."""
    vistos = set()
    extensiones = []
    for ext in indice["extensions"]:
        if ext["pkg"] in vistos:
            descartes["duplicadas"] += 1
            continue
        vistos.add(ext["pkg"])
        fuentes = []
        for fuente in ext["sources"]:
            if not fuente["baseUrl"]:
                # sin baseUrl no hay sitio que visitar; la fuente no sirve
                descartes["sin_baseurl"] += 1
                continue
            fuentes.append({
                "id": fuente["id"],
                "name": fuente["name"],
                "lang": fuente["lang"],
                "baseUrl": fuente["baseUrl"],
            })
        fuentes.sort(key=lambda fuente: fuente["id"])
        extensiones.append({
            "name": ext["name"],
            "pkg": ext["pkg"],
            "versionName": ext["versionName"],
            "field4": ext["field4"],
            "field5": ext["field5"],
            "field7": ext["field7"],
            "sources": fuentes,
        })
    extensiones.sort(key=lambda ext: ext["pkg"])
    return {
        "repo": indice["repo"],
        "name": indice["name"],
        "commit": indice["commit"],
        "generatedFrom": sha256_hex,
        "extensions": extensiones,
    }


def imprimir_resumen(catalogo, descartes):
    """Resumen en español de lo que quedó en el catálogo: sirve para revisar
    a ojo que el índice se parseó como se esperaba antes de commitearlo."""
    extensiones = catalogo["extensions"]
    fuentes = [fuente for ext in extensiones for fuente in ext["sources"]]
    urls = {fuente["baseUrl"] for fuente in fuentes}
    por_idioma = Counter(fuente["lang"] for fuente in fuentes)
    no_https = [fuente for fuente in fuentes
                 if not fuente["baseUrl"].startswith("https://")]
    con_varias = [ext for ext in extensiones if len(ext["sources"]) > 1]
    print("Extensiones: %d" % len(extensiones))
    print("Fuentes: %d" % len(fuentes))
    print("URLs base distintas: %d" % len(urls))
    print("Fuentes por idioma (top 15):")
    # orden fijo (cuenta descendente, idioma alfabético) para que dos
    # ejecuciones sobre el mismo índice impriman lo mismo
    for idioma, total in sorted(por_idioma.items(),
                               key=lambda par: (-par[1], par[0]))[:15]:
        print("  %s — %d" % (idioma or "(sin idioma)", total))
    print("URLs base que no son https: %d" % len(no_https))
    print("Extensiones con más de una fuente: %d" % len(con_varias))
    print("Descartadas: %d extensiones malformadas, %d fuentes malformadas, "
          "%d fuentes sin baseUrl, %d extensiones duplicadas por pkg"
          % (descartes["extensiones_malformadas"],
             descartes["fuentes_malformadas"],
             descartes["sin_baseurl"], descartes["duplicadas"]))


def _argumentos(argv):
    """Devuelve (entrada, salida). La salida por defecto es catalog.json al
    lado de este script: ahí vive el catálogo commiteado del repo."""
    salida = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                          "catalog.json")
    entrada = None
    i = 1
    while i < len(argv):
        arg = argv[i]
        if arg == "--out" and i + 1 < len(argv):
            salida = argv[i + 1]
            i += 2
        elif arg.startswith("--out="):
            salida = arg[len("--out="):]
            i += 1
        elif arg.startswith("-"):
            print("Error: opción desconocida: %s" % arg, file=sys.stderr)
            return None, salida
        elif entrada is None:
            entrada = arg
            i += 1
        else:
            print("Error: argumento de más: %s" % arg, file=sys.stderr)
            return None, salida
    return entrada, salida


def main(argv):
    if "-h" in argv[1:] or "--help" in argv[1:]:
        print(USO)
        return 0
    for flujo in (sys.stdout, sys.stderr):
        if hasattr(flujo, "reconfigure"):
            # por si el CI corre con locale C: preferimos una raya mal
            # pintada a un crash de UnicodeEncodeError
            flujo.reconfigure(encoding="utf-8", errors="replace")
    entrada, salida = _argumentos(argv)
    if entrada is None:
        print(USO, file=sys.stderr)
        return 2
    try:
        with open(entrada, "rb") as fh:
            crudo = fh.read()
    except OSError as err:
        print("Error: no se pudo leer %s (%s)"
              % (entrada, err.strerror or err), file=sys.stderr)
        return 2
    # gzip por número mágico (1f 8b), no por extensión: el índice se sirve a
    # veces comprimido y a veces crudo, y el archivo no dice cuál es
    if crudo[:2] == b"\x1f\x8b":
        try:
            datos = gzip.decompress(crudo)
        except (OSError, EOFError, zlib.error) as err:
            print("Error: gzip corrupto en %s (%s)" % (entrada, err),
                  file=sys.stderr)
            return 2
    else:
        datos = crudo
    try:
        indice, descartes = parse_indice(datos)
    except ValueError as err:
        print("Error: %s no es un índice protobuf válido (%s)"
              % (entrada, err), file=sys.stderr)
        return 2
    if not indice["extensions"]:
        print("Error: el índice no trae extensiones (malformadas: %d); "
              "no hay catálogo que escribir"
              % descartes["extensiones_malformadas"], file=sys.stderr)
        return 2
    catalogo = construir_catalogo(indice, hashlib.sha256(crudo).hexdigest(),
                                  descartes)
    texto = json.dumps(catalogo, ensure_ascii=False,
                       separators=(",", ":")) + "\n"
    try:
        with open(salida, "wb") as fh:
            fh.write(texto.encode("utf-8"))
    except OSError as err:
        print("Error: no se pudo escribir %s (%s)"
              % (salida, err.strerror or err), file=sys.stderr)
        return 2
    imprimir_resumen(catalogo, descartes)
    print("Catálogo: %s (%.1f KB)" % (salida, os.path.getsize(salida) / 1024.0))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
