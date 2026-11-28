# Especificación — Lector ligero de manga y anime (WebView + plugins)

> Documento original en español, tal como fue redactado por el autor. La versión canónica en inglés es [SPECIFICATION.md](SPECIFICATION.md).

> App Android nativa con enfoque de **lector** (referencia: Mihon), no de navegador.
> Motor web interno invisible (WebView del sistema). Plugins ligeros declarativos (ZIP de KB, no APKs).
> Peso objetivo: **< 30 MB** (estimado real: 12–17 MB). Nombre provisional: por definir.

---

## 1. Visión y principios

1. **La app es un lector; el WebView es un detalle de implementación.** Al abrir, siempre se muestra la biblioteca local (nativa, instantánea, offline). Nunca se abre un sitio automáticamente ni se muestra UI de navegador.
2. **Embed, no scraper.** El sitio se renderiza tal cual (su búsqueda, login, lector, CDN). El plugin solo maquilla y extrae. El mantenimiento es texto (selectores/reglas), no código compilado.
3. **Degradación elegante.** Todo lo que pueda romperse (extracción, checker) es opcional y cae al embed puro, que nunca se rompe.
4. **Plugins = datos.** ZIP de kilobytes con manifest + JS/CSS sandboxed. Sin DEX, sin código nativo de terceros, sin permisos de instalación para plugins.
5. **Ligereza medible.** Presupuesto de peso por componente, R8, sin librerías nativas, APK universal.
6. **Honestidad técnica.** Cada limitación conocida está documentada (§15); nada se "adivina".

Referencias: Mihon (UX de lector), Keiyoushi (modelo de repo, mejorado), Hermit / Native Alpha (precedentes de wrappers con userscripts).

---

## 2. Restricciones y presupuesto de peso

| Componente | Aprox. (release, R8) |
|---|---|
| Motor web (WebView del sistema, actualizado vía Play) | **0 MB** |
| Compose UI + Material3 + Navigation + Activity | ~3–4 MB |
| Room + WorkManager + DataStore | ~1.5–2 MB |
| Coil 3 (portadas + lector nativo) | ~1 MB |
| Media3 ExoPlayer + HLS + UI (player nativo) | ~3 MB |
| OkHttp + kotlinx.serialization + androidx.webkit | ~1.5 MB |
| Código propio + assets (dispatcher JS, iconos) | ~1 MB |
| **Total estimado** | **~12–17 MB ✅** |

- Sin `.so` → un solo APK universal, sin ABI splits.
- R8 full mode + `shrinkResources` + baseline profile.
- Techo duro: 30 MB. Cualquier dependencia nueva debe justificar su peso.

---

## 3. Stack técnico

| Área | Elección | Nota |
|---|---|---|
| Lenguaje / UI | Kotlin + Jetpack Compose (Material3), single-Activity | Navigation Compose |
| minSdk / target | **26** / última estable | WebView multiproceso (renderer sandboxed) desde Android 8; webkit 1.16+ exige minSdk 24 |
| Motor web | Android System WebView + **androidx.webkit 1.18.0** | APIs verificadas contra release notes oficiales |
| Persistencia | Room (biblioteca/historial), DataStore (prefs), JSON en files (plugins/repo) | |
| Imágenes | Coil 3 (coil-compose) | caché en disco → biblioteca offline |
| Video | Media3 ExoPlayer + HLS | usa MediaCodec de plataforma, sin nativos |
| Red | OkHttp (repo, checker JSON/RSS, updater) | streaming con progreso |
| Serialización | kotlinx.serialization-json | manifests, backup, índice |
| Background | WorkManager | checker periódico + expedited manual |
| Cripto | `java.security` (ECDSA P-256, SHA-256) | 0 dependencias extra |

---

## 4. Arquitectura general

```
┌────────────────────────────────────────────────────────┐
│ UI nativa (Compose)                                    │
│ Tour · Inicio · Actualizaciones · Plugins · Ajustes    │
│ SesiónWeb (chrome de lector) · LectorNativo · Player   │
├────────────────────────────────────────────────────────┤
│ Dominio                                                │
│ Biblioteca · Guardado · Checker · Updater · Backup     │
├──────────────┬──────────────┬──────────────────────────┤
│ core/data    │ core/plugin  │ core/web                 │
│ Room         │ manifest     │ WebSession               │
│ DataStore    │ loader ZIP   │ Profile por sitio        │
│ repo index   │ registry     │ dispatcher + bridge      │
│ OkHttp       │ firma/hash   │ adblock + headers        │
├──────────────┴──────────────┴──────────────────────────┤
│ Android System WebView (Chromium, proceso renderer     │
│ sandboxed por sitio) + WorkManager + instalador nativo │
└────────────────────────────────────────────────────────┘
```

Regla de dependencia: `ui → dominio → core`. El motor web nunca decide navegación de la app; solo reporta por bridge.

---

## 5. Estructura del proyecto

Un módulo `:app` con paquetes limpios (modularizar solo si crece):

```
app/src/main/
├── java/.../
│   ├── ui/
│   │   ├── tour/        (HorizontalPager, flag primer arranque)
│   │   ├── home/        (biblioteca, filtros, continuar)
│   │   ├── updates/     (feed, pull-to-refresh)
│   │   ├── plugins/     (lista, ajustes por plugin, borrado)
│   │   ├── web/         (sesión web, FAB guardar, búsqueda)
│   │   ├── reader/      (lector Compose Nivel 2)
│   │   ├── player/      (Media3 Nivel 2)
│   │   └── settings/    (ajustes, backup, updater UI)
│   ├── domain/          (casos de uso: guardar, chequear, actualizar app…)
│   ├── core/
│   │   ├── data/        (Room, DataStore, backup)
│   │   ├── plugin/      (modelo, loader, repo, verificación)
│   │   └── web/         (WebSession, dispatcher, bridge, adblock)
│   └── update/          (auto-updater de la app)
├── assets/
│   └── dispatcher.js    (~2 KB, único script base)
└── res/ …
```

Almacenamiento en disco:

```
files/plugins/<id>/            manifest.json, inject.js, style.css, icon.webp
files/repo/index.json          índice del repo (verificado)
files/backup/…                 export JSON
cache/coil/…                   portadas
getExternalFilesDir(DIRECTORY_DOWNLOADS)/update-<ver>.apk   (temporal, se borra tras instalar)
```

---

## 6. Modelo de datos (Room)

```kotlin
@Entity Item(
  id: Long, pluginId: String, url: String,          // url canónica del detalle
  type: MANGA|ANIME, title: String, coverUrl: String?,
  favorite: Boolean,                               // favorito independiente del estado
  status: NONE|PENDIENTE|EN_CURSO|COMPLETADO,        // "ver/leer después" = PENDIENTE
  lastUrl: String?, lastPosition: Long?, totalPages: Int?,
  addedAt: Long, lastReadAt: Long?
)
@Entity Category(id, name, order)
@Entity ItemCategoryCrossRef(itemId, categoryId)
@Entity Chapter(                                    // sirve para capítulo y episodio
  id, itemId, url, number: Float, title: String?,
  seen: Boolean, discoveredAt: Long
)
@Entity UpdateEvent(id, itemId, chapterId, timestamp, read: Boolean)
@Entity History(id, itemId, url, title, visitedAt)
@Entity Plugin(
  id: String, name: String, version: Int, type: String, enabled: Boolean,
  repoUrl: String?, settingsJson: String,           // overrides del usuario
  nextCheckAt: Long, checkerState: OK|SIN_VERIFICAR|DESACTIVADO
)
```

DataStore (prefs): `tour_done`, tema, tamaño grid, intervalo checker, solo wifi, repo URL, último check de update de app, canales de notificación opt-in.

**Progreso (honesto):** en embed lo reporta el plugin (patrón de URL de capítulo; `timeupdate` del `<video>` en anime). En player/lector nativo es exacto. Sin reglas → fallback "último abierto". Nunca se inventa progreso.

---

## 7. Sistema de plugins

### 7.1 Formato

ZIP de KB, sin código nativo:

```
plugin.zip
├── manifest.json   (obligatorio)
├── inject.js       (opcional, corre en isolated world)
├── style.css       (opcional)
└── icon.webp       (obligatorio, ≤ 512 px)
```

### 7.2 Manifest completo (ejemplo)

```json
{
  "id": "sitio-x",
  "name": "Sitio X",
  "version": 4,
  "type": "manga",
  "lang": "es",
  "baseUrl": "https://sitiox.com",
  "matches": ["https://sitiox.com/*", "https://*.sitiox.com/*"],
  "icon": "icon.webp",
  "thirdPartyCookies": false,
  "userAgent": null,
  "searchUrl": "https://sitiox.com/search?q=%s",
  "block": ["ads.example.com", "*.tracker.net"],
  "css": "style.css",
  "js": "inject.js",
  "detail": {
    "urlPattern": "^https://sitiox\\.com/(manga|anime)/[^/]+$",
    "title": "h1.title",
    "cover": "img.cover"
  },
  "checker": {
    "mode": "dom",
    "listUrl": "{itemUrl}",
    "items": ".chapter-list a",
    "url": "href",
    "title": "textContent"
  },
  "reader": { "images": ".reader img", "lazyAttr": "data-src", "next": "a.next" },
  "video":  { "sniff": [".m3u8"], "referer": "https://sitiox.com/" },
  "prerenderNext": "a.next@href"
}
```

Campos obligatorios: `id, name, version, type, baseUrl, matches, icon`. Todo lo demás es opcional y activa capas superiores. `checker.mode`: `json` (endpoint + campos), `rss`, `dom` (selectores). El checker es la única pieza rompible y es opcional (§10).

### 7.3 Ciclo de vida

`descargar ZIP → verificar SHA-256 contra índice → extraer a files/plugins/<id>/ → registrar en Room → habilitar`. Actualizar = reemplazar archivos + `version++` (los datos del usuario se conservan). Desactivar = no inyectar ni chequear, datos intactos. Eliminar = cascade total (§9.4).

### 7.4 Repo de plugins

- `index.json` firmado (ECDSA P-256, clave pública embebida en la app) con entradas `{id, name, version, type, url, sha256, size}`.
- Verificación: firma del índice → hash de cada ZIP → `matches` solo https → tamaño máximo (p. ej. 512 KB).
- Update de plugin = descarga de KB, sin reinstalar nada. Repos de terceros: el usuario añade URL; se advierte que no están firmados por el repo oficial.

### 7.5 Seguridad del plugin

- JS en **isolated world** (webkit 1.16+): no colisiona con la página ni la página puede manipularlo.
- Bridge con **whitelist de orígenes** (`matches`): ningún otro sitio puede llamar a la app.
- API nativa mínima (§8.3): nada de ficheros, sistema ni otras sesiones.
- Sin `addJavascriptInterface` global. Sin permisos Android para plugins.

---

## 8. Motor web (core/web)

### 8.1 Configuración de sesión (APIs verificadas, androidx.webkit 1.18)

```kotlin
// Al abrir un plugin (único punto de entrada a la web)
val profile = ProfileStore.getInstance().getOrCreateProfile(plugin.id) // cookies/storage aislados
WebViewCompat.setProfile(webView, profile)
profile.cookieManager.setAcceptThirdPartyCookies(webView, plugin.thirdPartyCookies)
WebViewCompat.addDocumentStartJavaScript(webView, dispatcher + configJson, plugin.matches)
WebViewCompat.addWebMessageListener(webView, "app", plugin.matches, bridgeListener)
```

- `addDocumentStartJavaScript`: garantizado antes de scripts de la página, **también en iframes** (players embebidos), limitado a `allowedOriginRules`.
- `addJavaScriptOnEvent` (1.16+): inyección con DOM listo para extracción.
- `JavaScriptReplyProxy.executeJavaScript`: respuesta en el mismo frame/world.
- Multi-perfil (1.9+): CookieManager, WebStorage y ServiceWorkerController **por sitio** → mini-apps aisladas. Feature check `MULTI_PROFILE`, fallback perfil default.
- Cada API nueva se usa con `WebViewFeature.isFeatureSupported(...)`; fallback: `evaluateJavascript` en `onPageStarted` (degradación, no crash).

### 8.2 Cookies, CAPTCHA y anti-detección

- Cookies persistentes + `CookieManager.flush()` en `onPause`/fin de sesión.
- Third-party cookies **off por defecto** (así viene WebView); on solo si el plugin lo declara (players en iframe, Turnstile).
- DOM storage y JavaScript ON; `setAlgorithmicDarkeningAllowed` para tema oscuro.
- UA sin el token `; wv`; `setUserAgentMetadata` coherente con el UA; Mozilla/5.0 (Linux; Android 17; SM-A102U) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.8037.58 Mobile Safari/537.36 ; quitar `X-Requested-With` (delata el package; API webkit 1.6+).
- Los CAPTCHAs pasan porque es Chromium real con sesión persistente; el usuario los resuelve una vez dentro de la sesión.

### 8.3 Bridge (protocolo JSON)

| Dirección | Mensaje | Payload | Efecto |
|---|---|---|---|
| web→app | `detailDetected` | url, title, cover, type | muestra FAB nativo "Guardar" |
| web→app | `progress` | url, position, duration/page, total | actualiza Item/Chapter |
| web→app | `pages` | urls[] | abre lector nativo (Nivel 2) |
| web→app | `video` | url, headers | ofrece player nativo (Nivel 2) |
| web→app | `checkResult` | itemId, chapters[] | feed de actualizaciones (checker) |
| app→web | `extractPages` / `extractVideo` | — | ordena extracción bajo demanda |

Todo mensaje se valida (esquema + origen). El FAB y los diálogos son **Compose overlay**, nunca HTML inyectado.

### 8.4 Red: adblock y headers

- `shouldInterceptRequest`: reglas `block` del plugin + lista global compiladas a **hash sets de dominios/sufijos → O(1)**. Bloqueado = respuesta vacía. Cero regex por request.
- `Profile.addCustomHeader` (1.15+): Referer por origen para CDNs de imágenes/video.
- Whitelist de dominios de challenge (no bloquear Turnstile/hCaptcha).

### 8.5 Rendimiento y estabilidad

- `WebViewCompat.startUpWebView` (estable 1.16): prewarm en background al abrir la app.
- `enqueuePreconnect` / `prefetchUrlAsync` al abrir sitio; `prerenderUrlAsync` del siguiente capítulo si el plugin define `prerenderNext`.
- **Máximo 1 WebView activo + 1 en cache**; destruir al salir; `onTrimMemory`.
- `onRenderProcessGone` → recrear sesión conservando URL (obligatorio; lint de webkit 1.17 lo exige).
- `setDownloadFaviconsEnabled(false)` donde no haga falta (ahorro de memoria/ancho de banda).
- Video en fullscreen: `WebChromeClient.onShowCustomView` + rotación; audio de fondo opcional con `setAudioMuted`.

---

## 9. UX / UI

### 9.1 Navegación

```
Tour (solo primer arranque; repetible desde Ajustes)
└── Scaffold — bottom nav:
    ├── Inicio          biblioteca nativa
    ├── Actualizaciones feed de novedades
    ├── Plugins         gestión; tocar = sesión web
    └── ⚙ (top bar)     Ajustes
SesiónWeb → LectorNativo / Player (opcionales)
```

Atrás en sesión web: primero historial del sitio, luego vuelve a la app. Sin pestañas, sin barra de URLs editable.

### 9.2 Tour inicial

`HorizontalPager`, 5 páginas: qué es la app → instalar plugins → guardar desde un sitio → actualizaciones → ajustes. Flag en DataStore. **Sin permisos aquí**: notificaciones se piden al activarlas; unknown-sources al primer update.

### 9.3 Inicio (biblioteca)

- Grid/lista de portadas (Coil, offline), badges de no leídos.
- Fila **"Continuar"** arriba (reanudar último).
- Favorito (flag) + estado (Pendiente/En curso/Completado) + categorías personalizables.
- Filtros por tipo (manga/anime), plugin, estado; orden por último leído/título/nuevos.
- Long-press → edición rápida (estado, categorías, eliminar con confirmación).

### 9.4 Guardar desde el sitio (puente web→biblioteca)

1. Dispatcher detecta página de detalle (`detail.urlPattern` + selectores) → `detailDetected`.
2. La app muestra **FAB nativo "Guardar"**.
3. Tap → bottom sheet: favorito/estado + categoría → `Item` en Room.
4. Sin reglas para esa página → fallback **marcador genérico** (URL + título + favicon). Guardar nunca se rompe del todo.

### 9.5 Sesión web

- Chrome de lector: atrás/adelante, título, menú (guardar, buscar, abrir en lector/player si aplica, ajustes del plugin).
- Búsqueda opcional: campo nativo que carga la plantilla `searchUrl` (`%s`). Resultados siguen siendo web.
- Indicador de carga nativo; errores con reintento; nunca pantalla en blanco sin acción.

### 9.6 Actualizaciones

- Feed agrupado por fecha (Hoy/Ayer/…), cada entrada: portada, título, capítulo/episodio nuevo → tap abre en sesión web (o lector nativo).
- Marcar visto individual y "marcar todo"; badge en bottom nav.
- Pull-to-refresh = chequeo manual (expedited).
- Notificación agrupada, canal propio, **opt-in por plugin**.
- Item con checker roto → "sin verificar"; abrirlo sigue funcionando.

### 9.7 Plugins

- Lista: icono, nombre, versión, tipo, estado del checker (OK / sin verificar / desactivado).
- Ajustes por plugin: cookies de terceros, UA, adblock, intervalo de chequeo, notificaciones, limpiar sesión/cookies.
- **Desactivar** (conserva datos) vs **Eliminar** (borrado total).
- Eliminar → diálogo con **inventario exacto**: "Se borrarán X guardados, Y capítulos, Z eventos, historial y la sesión/cookies de este sitio" → confirmación explícita → cascade: filas Room + archivos del plugin + `ProfileStore.deleteProfile(id)`. Sin borrados silenciosos.
- Añadir plugin: desde repo (lista con búsqueda) o ZIP local.

### 9.8 Ajustes

Apariencia (tema, tamaño grid) · Biblioteca (categorías, **backup/restore**) · Plugins (URL del repo) · Actualizaciones (intervalo, solo wifi, notificaciones) · App (buscar update, versión, repetir tour, limpiar caché).

**Backup/restore**: JSON versionado con items, categorías, capítulos, plugins (id+versión+repo) y prefs. **No** incluye cookies ni sesiones. Restore re-descarga plugins del repo.

---

## 10. Checker de actualizaciones (detalle)

**Premisa honesta:** el embed puro no puede generar feed de novedades. El checker declarativo es el equivalente mantenible al scraping de Mihon, y es opcional por plugin.

1. **Fuente preferente:** endpoint JSON/RSS del sitio (estable). Fallback: selectores DOM de la lista de capítulos (`checker.mode: dom`).
2. **Ejecución:** WorkManager periódico (6/12/24 h, configurable; constraints red, opcional wifi+batería). Un worker selecciona items con `nextCheckAt` vencido (respeta intervalo por plugin).
3. **Mecánica:** cola **secuencial** en un WebView oculto reutilizado (hilo principal), **con el mismo Profile del plugin** (comparte login), timeout por item (~30 s), tope por tanda, delay entre peticiones al mismo host. JSON/RSS se resuelve con OkHttp sin WebView.
4. **Resultado:** compara con `Chapter` almacenado → nuevos → `UpdateEvent` → feed + notificación. `flush()` de cookies al final; destruir WebView oculto.
5. **Fallo:** `checkerState = SIN_VERIFICAR`, se reintenta en el siguiente ciclo; el item sigue abriéndose (Nivel 0 intacto).
6. Manual: pull-to-refresh → `OneTimeWorkRequest` expedited.

---

## 11. Auto-updater de la app (detalle)

Pipeline completo, sin salir de la app:

1. **Check:** GitHub Releases API (`/repos/<owner>/<app>/releases/latest`) al abrir (throttle 24 h) + botón manual en Ajustes. Compara contra `versionCode` (nunca downgrade).
2. **Diálogo** con changelog (body del release) → "Descargar".
3. **Descarga:** OkHttp streaming a `getExternalFilesDir(DIRECTORY_DOWNLOADS)` → progreso como `Flow` → **barra nativa con % en vivo**, cancelar/reanudar (Range). Sin permisos de almacenamiento.
4. **Verificación previa:** SHA-256 del asset (publicado en el release) + **firma del APK coincide con el certificado de la app instalada** (`getPackageArchiveInfo` con `GET_SIGNING_CERTIFICATES`). Corrupto o mal firmado → abortado y borrado.
5. **Instalación:** `FileProvider` + `ACTION_VIEW` (`application/vnd.android.package-archive`) + `FLAG_GRANT_READ_URI_PERMISSION` → **instalador nativo del sistema**.
6. **Permiso:** `REQUEST_INSTALL_PACKAGES` en manifest; si `canRequestPackageInstalls()` es false → guía de un toque a permitir orígenes desconocidos (una sola vez).
7. APK temporal se borra tras instalar/cancelar.

**Límite honesto:** sin root, el último paso siempre requiere confirmación del usuario en el instalador. Ninguna app se auto-instala en silencio.

---

## 12. Capas de degradación

| Nivel | Qué es | Mantenimiento | Si el sitio cambia |
|---|---|---|---|
| 0 | Embed puro fullscreen | cero | sigue funcionando |
| 1 | CSS/JS cosmético del plugin | texto | se ignora la regla, Nivel 0 |
| 2 | Extracción → lector Compose+Coil / Media3+HLS | selectores | cae a Nivel 0 automáticamente |
| Checker | Feed de novedades (§10) | selectores/endpoint | "sin verificar", abrir sigue funcionando |

---

## 13. Seguridad y permisos

- **Permisos:** `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (opt-in en contexto), `REQUEST_INSTALL_PACKAGES` (updater). WorkManager añade sus receivers estándar. **Nada** de almacenamiento compartido, accesibilidad ni instalación de APKs de terceros (plugins no son APKs).
- Bridge: whitelist de orígenes + esquema de mensajes + API mínima.
- Plugins: isolated world, sin código nativo, índice firmado, hash por ZIP, https obligatorio, límite de tamaño.
- Updater: hash + firma del certificado propio antes de invocar al instalador.
- WebView: renderer sandboxed por sitio (multiproceso), perfiles aislados, sin `file://` accesible desde web.
- Nota legal: la app es un motor; el contenido y los ToS son de cada sitio. El repo oficial no incluye contenido.

---

## 14. Rendimiento y memoria

- Arranque: biblioteca local primero (Room+Coil), prewarm de WebView en background → primer sitio abre rápido.
- 1 WebView activo + 1 cacheado; renderer sandboxed absorbe la RAM del sitio; `onTrimMemory` libera cache.
- Adblock O(1) en `shouldInterceptRequest`; Coil con caché en disco; Compose lazy lists; baseline profile; R8 full mode.
- Métricas opcionales: `NavigationListener` (FCP/LCP) para depurar plugins lentos.

---

## 15. Limitaciones conocidas (honestidad)

1. **DRM (Widevine/EME)** en WebView es limitado: sitios legales con DRM no van finos; HLS plano sí (Media3).
2. **Service Workers** funcionan en WebView moderno pero con quirks (p. ej. IndexedDB desde SW); algún sitio PWA degrada.
3. **Fragmentación de WebView** (dispositivos sin Play): feature checks + fallback `evaluateJavascript`; algunas APIs (isolated worlds, multi-perfil) pueden no estar.
4. **Checker** es la única capa rompible; es opcional, textual y degrada a "sin verificar".
5. **Auto-instalación silenciosa imposible** sin root; siempre confirma el instalador del sistema.
6. **Progreso en embed** es aproximado si el plugin no define reglas; exacto solo en player/lector nativo.
7. Sitios con anti-bot agresivo pueden exigir interacción manual (que en embed hace el usuario).

---

## 16. Roadmap

| Fase | Contenido | Criterio de aceptación |
|---|---|---|
| **F0 — Lector usable** | Shell Compose + tour + Room + instalar plugin local + sesión web (perfil/cookies/inyección/bridge) + FAB guardar + Inicio básico | Guardar un manga desde un sitio y reabrirlo desde biblioteca sin conexión |
| **F1 — Actualizaciones** | Checker (json/rss/dom) + pestaña Actualizaciones + notificaciones opt-in + estados del checker | Un item guardado detecta capítulo nuevo en background y aparece en el feed |
| **F2 — Distribución** | Repo de plugins firmado + gestión completa (desactivar/eliminar con inventario) + auto-updater de la app con % en vivo | Instalar plugin desde repo; update de app descargado, verificado e instalado sin salir |
| **F3 — Nativos + datos** | Lector Compose+Coil, player Media3+HLS, prerender siguiente capítulo, backup/restore | Extracción funciona y cae a embed si falla; backup restaura biblioteca en instalación limpia |

---

## 17. Referencias verificadas

- androidx.webkit (release notes 1.9–1.18): https://developer.android.com/jetpack/androidx/releases/webkit
- WebViewCompat (API): https://developer.android.com/reference/androidx/webkit/WebViewCompat
- Cookies de terceros en WebView (off por defecto): https://caniwebview.com/features/cookies/
- Service Workers en WebView: https://docs.median.co/docs/service-workers
- Mihon (referencia UX): https://github.com/mihonapp/mihon
- Keiyoushi (referencia repo): https://github.com/keiyoushi
- Precedentes del patrón: Hermit (https://hermit.chimbori.com), Native Alpha (https://github.com/cylonid/NativeAlphaForAndroid)
