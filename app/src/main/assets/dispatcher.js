/**
 * Komorebi dispatcher (§8.1/§8.3, issues #7/#18) — the only base script.
 * Injected at document start into every frame allowed by the plugin
 * `matches`. Talks through the `app` bridge; no-ops when unavailable
 * (§15.3 degradation, never a page crash).
 */
(function () {
  "use strict";
  var cfg = window.__komorebiConfig;
  if (!cfg) return;
  var isTop = window.top === window.self;

  function send(type, payload) {
    try {
      if (window.app && typeof window.app.postMessage === "function") {
        window.app.postMessage(JSON.stringify({ type: type, payload: payload }));
      }
    } catch (e) { /* degradation: never break the page */ }
  }

  function query(sel) {
    try { return document.querySelector(sel); } catch (e) { return null; }
  }

  function queryAll(sel) {
    try { return Array.prototype.slice.call(document.querySelectorAll(sel)); } catch (e) { return []; }
  }

  function abs(url) {
    try { return new URL(url, location.href).href; } catch (e) { return null; }
  }

  /* Detail detection (§8.3): polls until the selectors resolve (≈5 s) —
     no FAB, no guess (§6: progress is never invented). */
  var detail = cfg.detail || null;
  var detailSent = false;
  var attempts = 0;

  function detectDetail() {
    if (detailSent || !detail || !isTop) return;
    if (detail.urlPattern) {
      try {
        if (!new RegExp(detail.urlPattern).test(location.href)) return;
      } catch (e) { return; }
    }
    var titleEl = detail.title ? query(detail.title) : null;
    var title = titleEl ? (titleEl.textContent || "").trim() : null;
    var coverEl = detail.cover ? query(detail.cover) : null;
    var cover = coverEl && (coverEl.getAttribute("src") || coverEl.getAttribute("data-src"));
    if (!title && !cover) return;
    detailSent = true;
    send("detailDetected", {
      url: location.href,
      title: title,
      cover: cover || null,
      type: cfg.type || null,
    });
  }

  var timer = setInterval(function () {
    detectDetail();
    if (detailSent || ++attempts >= 10) clearInterval(timer);
  }, 500);
  detectDetail();

  /* Progress (§6): manga = chapter URL pattern, once per page open (top
     frame); anime = <video> timeupdate, any frame, one tick per 5 s. */
  var progress = cfg.progress || null;
  if (progress && progress.chapterPattern && isTop) {
    try {
      if (new RegExp(progress.chapterPattern).test(location.href)) {
        send("progress", { url: location.href, position: null, duration: null });
      }
    } catch (e) { /* invalid pattern: no progress */ }
  }

  var lastTick = 0;
  document.addEventListener("timeupdate", function (ev) {
    var v = ev.target;
    if (!v || v.tagName !== "VIDEO") return;
    var now = Date.now();
    if (now - lastTick < 5000) return;
    lastTick = now;
    send("progress", {
      url: location.href,
      position: v.currentTime,
      duration: v.duration,
    });
  }, true);

  /* Level 2 extraction (§8.3, #18): the app calls __komorebiExtractPages()
     (evaluate — no reply proxy needed); the dispatcher reads the
     whitelisted `reader` rules and answers with `pages` {urls, nextUrl,
     nextChapterUrl}. Broken selectors → empty urls → app falls back to
     Level 0 (§12). Nothing here ever throws. */
  function extractImages(rules) {
    if (!rules || !rules.images) return [];
    var out = [];
    queryAll(rules.images).forEach(function (img) {
      var raw = rules.lazyAttr
        ? (img.getAttribute(rules.lazyAttr) || img.getAttribute("src"))
        : img.getAttribute("src");
      if (!raw) return;
      raw = raw.trim();
      if (raw.indexOf("http") !== 0) return; // data:/blob: placeholders out
      var url = abs(raw);
      if (url && out.indexOf(url) < 0) out.push(url);
    });
    return out;
  }

  function extractHref(sel) {
    if (!sel) return null;
    var el = query(sel);
    var raw = el && el.getAttribute("href");
    return raw ? abs(raw) : null;
  }

  window.__komorebiExtractPages = function () {
    var rules = cfg.reader || null;
    var urls = isTop ? extractImages(rules) : [];
    send("pages", {
      url: location.href,
      urls: urls,
      nextUrl: urls.length > 0 ? extractHref(rules && rules.next) : null,
      nextChapterUrl: urls.length > 0 ? extractHref(cfg.prerenderNext) : null,
    });
  };

  /* app → web (§8.3): extractPages answered by the global above;
     extractVideo stays reserved for #19. */
  try {
    if (window.app) {
      window.app.onmessage = function (msg) {
        try {
          var raw = msg && msg.data !== undefined ? msg.data : msg;
          var m = typeof raw === "string" ? JSON.parse(raw) : raw;
          if (m && m.type === "extractPages") {
            window.__komorebiExtractPages();
          }
        } catch (e) { /* not our protocol */ }
      };
    }
  } catch (e) { /* no bridge */ }
})();
