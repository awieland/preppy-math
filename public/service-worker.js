// The placeholder below is replaced by CI (see .github/workflows/pages.yml)
// with a hash of the deployed app files, so every release that changes the
// app gets a new cache name -- and a byte-different service worker, which is
// what makes browsers install it and triggers the page's reload-on-update
// logic. In local dev builds the placeholder stays as-is; the app doesn't
// register this worker unless it's a release build.
const CURRENT_CACHE_NAME = 'math-practice-__BUILD_ID__';

const FILES_TO_CACHE = [
  './',
  './index.html',
  './manifest.json',
  './css/style.css',
  './js/main.js'
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CURRENT_CACHE_NAME).then(cache => {
      // cache: 'reload' bypasses the browser's HTTP cache. GitHub Pages sends
      // max-age=600, so a plain addAll() could store a stale copy of a file
      // that was just redeployed.
      return cache.addAll(
        FILES_TO_CACHE.map(url => new Request(url, { cache: 'reload' }))
      );
    }).then(() => self.skipWaiting()) // immediately activate the new SW
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys().then(cacheNames => {
      return Promise.all(
        cacheNames.map(cache => {
          // Delete old caches that don't match the current version
          if (cache !== CURRENT_CACHE_NAME) {
            return caches.delete(cache);
          }
        })
      );
    }).then(() => self.clients.claim()) // take control of all clients immediately
  );
});

self.addEventListener('fetch', event => {
  const { request } = event;
  if (request.method !== 'GET') return;

  event.respondWith(
    // ignoreSearch so that e.g. manifest.json?v=2 matches the cached entry.
    caches.match(request, { ignoreSearch: true }).then(cached => {
      if (cached) return cached;

      return fetch(request).then(response => {
        // Also keep same-origin files that aren't in the precache list
        // (icons, for instance) so they work offline after first use.
        if (response.ok && new URL(request.url).origin === self.location.origin) {
          const copy = response.clone();
          caches.open(CURRENT_CACHE_NAME).then(cache => cache.put(request, copy));
        }
        return response;
      });
    })
  );
});
