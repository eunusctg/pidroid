'use strict';
const CACHE_NAME = 'pidroid-shell-v1';
const SHELL_ASSETS = [
  '/',
  '/favicon.svg?v=2',
  '/favicon.ico?v=2',
  '/manifest.webmanifest',
  '/pwa/icon-192.png',
  '/pwa/icon-512.png',
  '/pwa/icon-512-maskable.png',
  '/pwa/apple-touch-icon.png',
  '/vendor/JetBrainsMono-Regular.woff2?v=2.304',
];

const NEVER_CACHE_PREFIXES = ['/api/', '/mcp', '/hooks/', '/desktop/', '/share/api/'];

function shouldBypass(url) {
  if (url.origin !== self.location.origin) return true;
  return NEVER_CACHE_PREFIXES.some(prefix => url.pathname === prefix || url.pathname.startsWith(prefix));
}

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE_NAME)
      .then(cache => Promise.allSettled(SHELL_ASSETS.map(url => cache.add(url))))
      .then(() => self.skipWaiting())
  );
});

self.addEventListener('activate', event => {
  event.waitUntil(
    caches.keys()
      .then(keys => Promise.all(keys.filter(key => key !== CACHE_NAME).map(key => caches.delete(key))))
      .then(() => self.clients.claim())
  );
});

self.addEventListener('fetch', event => {
  const req = event.request;
  if (req.method !== 'GET') return;
  let url;
  try { url = new URL(req.url); } catch { return; }
  if (shouldBypass(url)) return;

  if (req.mode === 'navigate') {
    event.respondWith(
      fetch(req)
        .then(res => {
          if (res && res.ok && res.type === 'basic') {
            const copy = res.clone();
            caches.open(CACHE_NAME).then(cache => cache.put('/', copy)).catch(() => {});
          }
          return res;
        })
        .catch(() => caches.match('/').then(cached => cached || new Response(
          '<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>PiDroid — Offline</title><style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0D182A;color:#e8eefc;font:15px/1.5 system-ui,sans-serif;text-align:center;padding:24px}h1{margin:0 0 8px;font-size:22px}p{margin:0;color:#9fb0cc}</style></head><body><main><h1>PiDroid is unreachable</h1><p>Check that the server app is running on your phone and try again.</p></main></body></html>',
          {status: 503, headers: {'Content-Type': 'text/html; charset=utf-8'}}
        )))
    );
    return;
  }

  // Only cache static shell assets (never dynamic or credential endpoints).
  if (url.pathname.startsWith('/pwa/') || url.pathname.startsWith('/vendor/') || url.pathname.startsWith('/module-icons/') ||
      url.pathname === '/favicon.svg' || url.pathname === '/favicon.ico' || url.pathname === '/manifest.webmanifest') {
    event.respondWith(
      fetch(req)
        .then(res => {
          if (res && res.ok && res.type === 'basic') {
            const copy = res.clone();
            caches.open(CACHE_NAME).then(cache => cache.put(req, copy)).catch(() => {});
          }
          return res;
        })
        .catch(() => caches.match(req))
    );
  }
});
