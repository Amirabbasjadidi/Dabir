// Dabir service worker (HTTPS only; browsers do not run service workers over plain HTTP).
// The app shell works offline: pages fall back to the cached index.html, hashed assets are cached on first use.
// The API is never cached; tasks live in the page's own offline store (src/app/local.ts).
const CACHE = 'dabir-v1'
const SHELL = ['/', '/manifest.webmanifest', '/icon-192.png', '/logo.svg']

self.addEventListener('install', (e) => {
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(SHELL)).then(() => self.skipWaiting()))
})

self.addEventListener('activate', (e) => {
  e.waitUntil(caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim()))
})

self.addEventListener('fetch', (e) => {
  const url = new URL(e.request.url)
  if (e.request.method !== 'GET' || url.origin !== location.origin || url.pathname.startsWith('/api/')) return
  if (e.request.mode === 'navigate') {
    // Network first, so a new version shows at once; the cached shell when offline.
    e.respondWith(fetch(e.request).then((r) => {
      const copy = r.clone()
      caches.open(CACHE).then((c) => c.put('/', copy))
      return r
    }).catch(() => caches.match('/')))
    return
  }
  // shortcut: old hashed assets stay in the cache until the cache name changes; fine at this app's size.
  e.respondWith(caches.match(e.request).then((hit) => hit || fetch(e.request).then((r) => {
    if (r.ok) { const copy = r.clone(); caches.open(CACHE).then((c) => c.put(e.request, copy)) }
    return r
  })))
})
