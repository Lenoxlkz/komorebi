# tools/plugins — empaquetado de plugins (issue #24)

Convierte un directorio fuente en `repo/plugins/<id>-<version>.zip`: la app
re-valida todo al instalar; estas herramientas rechazan antes lo mismo.

## Flujo del autor (desde la raíz del repo)

```bash
mkdir plugin-src      # escribir manifest.json según docs/PLUGIN_FORMAT.md
python3 tools/plugins/gen_icon.py plugin-src      # icon.webp 192×192
python3 tools/plugins/build_plugin.py plugin-src  # valida y empaqueta
```

El maintainer publica con `--publish` (requiere `node` y `tools/repo/private.pem`,
gitignored): corre `tools/repo/build_index.mjs` y `tools/repo/sign_index.mjs`.
Sin `--publish`, build_plugin.py imprime el flujo manual de 3 comandos.

## Garantías de validación

- Requeridos como `PluginManifestParser`: `id` (`^[A-Za-z0-9][A-Za-z0-9._-]*$`),
  `name` no vacío, `version` entero JSON >= 1, `type` manga|anime, `baseUrl`
  https, `matches` no vacío y https-only, `icon` presente en el directorio.
- Opcionales por tipo estricto (`block`, `detail.urlPattern`, `checker.mode`,
  `reader.images`, `video.sniff`...); claves de nivel superior desconocidas →
  error (atrapa typos). `urlPattern` solo compila como regex de Python: es
  una red de typos, no una garantía (la app lo ejecuta como regex de JS).
- Icono WebP legible y <= 512 px por lado; ZIP <= 512 KB, determinista (misma
  fuente → mismos bytes), `manifest.json` como primera entrada.
- Iconos: `gen_icon.py` produce un PLACEHOLDER determinista (pastel del
  sha256 del `id` + inicial del `name`), NO la marca del sitio; el real va a mano.
