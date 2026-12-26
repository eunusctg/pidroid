// Run with node --test tests/landing-page.test.cjs (no dependencies).
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const html = fs.readFileSync('app/src/main/assets/www-landing.html', 'utf8');
const pathsKt = fs.readFileSync('app/src/main/java/dev/homedroid/Paths.kt', 'utf8');
const appsJson = JSON.parse(fs.readFileSync('app/src/main/assets/apps.json', 'utf8'));
const resourcesJson = JSON.parse(fs.readFileSync('app/src/main/assets/resources.json', 'utf8'));

test('landing page is self-contained, Pi-free, and has valid inline JS', () => {
  assert.ok(html.includes('<title>PiDroid'), 'Expected PiDroid title');
  assert.ok(!html.includes('π') && !html.includes('&#960;') && !html.includes('&pi;'), 'Must not contain Pi symbol');
  assert.ok(!/https?:\/\/(cdn|fonts\.googleapis|unpkg|cdnjs)/i.test(html), 'Must not depend on external CDNs');
  assert.ok(html.includes('scene3d'), 'Expected 3D canvas background');
  assert.ok(html.includes('preserve-3d'), 'Expected CSS 3D transforms');
  assert.ok(html.includes('prefers-reduced-motion'), 'Expected reduced motion support');
  assert.ok(html.includes('pocket server.'), 'Expected "pocket server." headline');
  assert.ok(!html.includes('3D pocket server.'), 'Must not say "3D pocket server."');
  assert.ok(!html.includes('Caddy :8080'), 'Header must not display Caddy :8080 badge');
  assert.ok(html.includes('pidroid-release.apk'), 'Expected stable APK download link');
  assert.ok(html.includes('pidroid-debug.apk'), 'Expected debug APK download link');
  assert.ok(html.includes('Eunus Uddin'), 'Expected developer name');
  assert.ok(html.includes('eunusuddin@gmail.com'), 'Expected developer email');
  assert.ok(html.includes('PayPal') && html.includes('eunusctg@gmail.com') && html.includes('eunusctg%40gmail.com'), 'Expected PayPal donation link and email');
  assert.ok(html.includes('Patreon') && html.includes('Buy Me a Coffee'), 'Expected Patreon and Buy Me a Coffee support');
  assert.ok(html.includes('Premium Features'), 'Expected upcoming premium features card');
  assert.ok(html.includes('&copy; 2026'), 'Expected copyright notice in footer');
  assert.ok(html.includes('backdrop-filter'), 'Expected glassmorphism backdrop blur');
  const caddyMentions = (html.match(/Caddy/gi) || []).length;
  assert.ok(caddyMentions <= 1, `Expected minimal Caddy mentions, found ${caddyMentions}`);
  const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
  assert.ok(scriptMatch, 'Expected inline script block');
  assert.doesNotThrow(() => new vm.Script(scriptMatch[1]), 'Inline script must parse cleanly');
});

test('Paths.kt seeds ~/www/index.html from www-landing.html only when missing or legacy stub', () => {
  assert.ok(pathsKt.includes('www-landing.html'), 'Expected LANDING_ASSET reference');
  assert.ok(pathsKt.includes('!f.exists() || f.readText() == DEFAULT_INDEX'), 'Must not overwrite custom user sites');
});

test('all new catalog modules use unique ports and have resource entries', () => {
  const ports = new Map();
  for (const app of appsJson) {
    assert.ok(!ports.has(app.port), `Duplicate port ${app.port} on ${app.id} and ${ports.get(app.port)}`);
    ports.set(app.port, app.id);
    assert.ok(resourcesJson[app.id], `Missing resources.json entry for ${app.id}`);
  }
  const discourse = appsJson.find(a => a.id === 'discourse');
  assert.equal(discourse.connection.usernameFile, '@data/discourse/.homedroid-username');
  const srvScript = discourse.services.find(s => s.name === 'server').run.join('\n');
  assert.ok(srvScript.includes('HAS_MAIL_ENV'), 'Discourse must leave email/SMTP unlocked unless .homedroid-mail.env exists');
  assert.ok(srvScript.includes('skip_email_validation'), 'Discourse must disable admin email verification');
  assert.ok(!srvScript.includes('DISCOURSE_REDIS_HOST:+'), 'No stray nested interpolation typo');
});
