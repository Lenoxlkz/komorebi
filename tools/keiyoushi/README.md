# Catálogo de sitios del índice de Keiyoushi (issue #24)

`parse_index.py` convierte el índice de extensiones de Keiyoushi —el protobuf
que ya usan Tachiyomi/Mihon, con o sin gzip— en `catalog.json`: la lista de
sitios (id, nombre, idioma y baseUrl de cada fuente) que usan los autores de
plugins para elegir a qué sitio le escriben un plugin real.

```bash
python3 tools/keiyoushi/parse_index.py <index.pb> [--out catalog.json]
```

Solo Python 3 estándar (gzip, json, hashlib, collections): nada que instalar.
Además del catálogo imprime un resumen en español (extensiones, fuentes,
idiomas, URLs no https) para revisar a ojo antes de commitear.

El catálogo queda en `tools/keiyoushi/catalog.json` (la salida por defecto,
junto al script) y se commitea como dato generado: solo metadatos de sitios,
nunca contenido. `generatedFrom` lleva el sha256 del índice de origen, para
saber de qué snapshot salió.

Una aclaración honesta: las extensiones de Keiyoushi son APKs, y un APK es
código compilado — no son plugins de Komorebi (spec §7: ZIPs declarativos).
De ellas solo tomamos la *lista de sitios* como catálogo de referencia.
