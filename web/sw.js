// Keeps the app shell on the phone so it opens instantly; the API always goes to the Pi.
const CACHE = "roomlights-v6";
const SHELL = ["/", "/static/css/app.css", "/static/js/app.js", "/static/js/ui.js", "/static/js/controls.js", "/static/js/scene.js",
  "/static/js/plan.js", "/static/js/sceneart.js", "/static/js/geometry.js", "/static/js/theme.js", "/static/vendor/three.module.min.js", "/static/vendor/three.core.min.js",
  "/static/vendor/OrbitControls.js", "/static/manifest.json", "/static/icon-192.png"];
self.addEventListener("install", e => { e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting())); });
self.addEventListener("activate", e => { e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim())); });
self.addEventListener("fetch", e => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET" || url.pathname.startsWith("/api/")) return;
  // network first (so updates on the Pi show at once), cache when offline
  e.respondWith(fetch(e.request).then(r => { const c = r.clone(); caches.open(CACHE).then(cc => cc.put(e.request, c)); return r; })
    .catch(() => caches.match(e.request)));
});
