'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const {createMockServer} = require('./dashboard-mock/server.cjs');

const ASSETS = path.join('app', 'src', 'main', 'assets');

test('manifest.webmanifest is valid and points to bundled Pi-free icons', () => {
  const manifest = JSON.parse(fs.readFileSync(path.join(ASSETS, 'manifest.webmanifest'), 'utf8'));
  assert.equal(manifest.name, 'PiDroid');
  assert.equal(manifest.short_name, 'PiDroid');
  assert.equal(manifest.display, 'standalone');
  assert.equal(manifest.start_url, '/');
  assert.equal(manifest.background_color, '#0D182A');
  assert.ok(Array.isArray(manifest.icons) && manifest.icons.length >= 3);
  for (const icon of manifest.icons) {
    assert.ok(icon.src.startsWith('/pwa/'), icon.src);
    const file = path.join(ASSETS, icon.src.slice(1));
    assert.ok(fs.existsSync(file) && fs.statSync(file).size > 0, `missing icon ${file}`);
  }
  assert.ok(fs.existsSync(path.join(ASSETS, 'pwa', 'apple-touch-icon.png')));
  assert.ok(fs.existsSync(path.join(ASSETS, 'pwa', 'favicon.ico')));
});

test('sw.js parses cleanly and never caches API or credential endpoints', () => {
  const sw = fs.readFileSync(path.join(ASSETS, 'sw.js'), 'utf8');
  assert.doesNotThrow(() => new vm.Script(sw, {filename: 'sw.js'}));
  for (const prefix of ['/api/', '/mcp', '/hooks/', '/desktop/', '/share/api/']) {
    assert.ok(sw.includes(prefix), `sw.js must bypass ${prefix}`);
  }
  assert.ok(sw.includes('caches.delete(key)'));
});

test('dashboard.html and direct-share.html reference PWA assets and cache-busted favicon', () => {
  const html = fs.readFileSync(path.join(ASSETS, 'dashboard.html'), 'utf8');
  assert.ok(html.includes('<link rel="manifest" href="/manifest.webmanifest">'));
  assert.ok(html.includes('<link rel="icon" type="image/svg+xml" href="/favicon.svg?v=2">'));
  assert.ok(html.includes('<link rel="icon" href="/favicon.ico?v=2" sizes="any">'));
  assert.ok(html.includes('<link rel="apple-touch-icon" href="/pwa/apple-touch-icon.png">'));
  assert.ok(html.includes("navigator.serviceWorker.register('/sw.js'"));
  assert.ok(!html.includes('src="/favicon.svg"'), 'all brand images should use cache-busted ?v=2');

  const share = fs.readFileSync(path.join(ASSETS, 'direct-share.html'), 'utf8');
  assert.ok(share.includes('href="/favicon.svg?v=2"'));
  assert.ok(share.includes('src="/favicon.svg?v=2"'));
});

test('Dashboard.kt serves PWA manifest, service worker, favicon.ico, and /pwa/* with proper CSP', () => {
  const kt = fs.readFileSync(path.join('app', 'src', 'main', 'java', 'dev', 'homedroid', 'Dashboard.kt'), 'utf8');
  assert.ok(kt.includes('r.path == "/manifest.webmanifest"'));
  assert.ok(kt.includes('r.path == "/sw.js"'));
  assert.ok(kt.includes('Service-Worker-Allowed'));
  assert.ok(kt.includes('r.path == "/favicon.ico"'));
  assert.ok(kt.includes('r.path.startsWith("/pwa/")'));
  assert.ok(kt.includes("worker-src 'self'"));
  assert.ok(kt.includes("manifest-src 'self'"));
  assert.ok(kt.includes('.put("pending", password == null)'));
});

test('mock server serves manifest, service worker, favicon.ico, and PNG icons', async t => {
  const server = createMockServer({log() {}, delayMs: 0, jobStepMs: 1});
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  t.after(() => { server.closeAllConnections(); server.close(); });
  const base = `http://127.0.0.1:${server.address().port}`;
  for (const [route, type] of [
    ['/manifest.webmanifest', 'application/manifest+json'],
    ['/sw.js', 'text/javascript'],
    ['/favicon.ico', 'image/x-icon'],
    ['/pwa/icon-192.png', 'image/png'],
    ['/pwa/icon-512.png', 'image/png'],
    ['/pwa/apple-touch-icon.png', 'image/png'],
  ]) {
    const res = await fetch(base + route);
    assert.equal(res.status, 200, route);
    assert.ok((res.headers.get('content-type') || '').includes(type), `${route}: ${res.headers.get('content-type')}`);
  }
});
