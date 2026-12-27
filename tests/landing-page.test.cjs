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
  assert.ok(!/eunusuddin@gmail\.com|eunusctg@gmail\.com|eunusctg%40gmail\.com|mailto:/i.test(html), 'Must hide all email addresses and mailto links');
  assert.ok(!/Eunus Uddin|MOHAMMAD EUNUS/i.test(html), 'Must remove personal developer name from landing page');
  assert.ok(html.includes('https://www.buymeacoffee.com/eunus'), 'Expected Buy Me a Coffee link');
  assert.ok(html.includes('Buy Me a Coffee'), 'Expected Buy Me a Coffee label');
  assert.ok(html.includes('width: 217px') && html.includes('height: 60px'), 'Expected 217x60 Buy Me a Coffee badge dimensions');
  assert.ok(html.includes('Premium Features'), 'Expected upcoming premium features card');
  assert.ok(html.includes('&copy; 2026 <strong>PiDroid</strong>'), 'Expected PiDroid-only copyright notice in footer');
  assert.ok(html.includes('backdrop-filter'), 'Expected glassmorphism backdrop blur');
  assert.ok(html.includes('96+'), 'Expected updated 96+ module count');
  assert.ok(!/Open Dashboard|navDash|heroDash|ctaDash|8800/i.test(html), 'Landing page must not expose or link to admin panel/port 8800');
  const caddyMentions = (html.match(/Caddy/gi) || []).length;
  assert.ok(caddyMentions <= 1, `Expected minimal Caddy mentions, found ${caddyMentions}`);
  const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
  assert.ok(scriptMatch, 'Expected inline script block');
  assert.doesNotThrow(() => new vm.Script(scriptMatch[1]), 'Inline script must parse cleanly');
});

test('dashboard.html includes PiDroid copyright footer and modern glass/animation rules', () => {
  const dash = fs.readFileSync('app/src/main/assets/dashboard.html', 'utf8');
  assert.ok(dash.includes('&copy; 2026 <strong>PiDroid</strong>'), 'Expected PiDroid copyright footer on dashboard');
  assert.ok(dash.includes('pd-footer'), 'Expected footer style class');
  assert.ok(dash.includes('login-footer'), 'Expected sign-in page copyright footer');
  assert.ok(dash.includes('loginNet') && dash.includes('loginHttpWarn'), 'Expected connection security badge on sign-in');
  assert.ok(dash.includes('loginCaps') && dash.includes('getModifierState'), 'Expected Caps Lock indicator on sign-in');
  assert.ok(dash.includes('loginLock') && dash.includes('startLoginLock'), 'Expected lockout countdown UI on sign-in');
  assert.ok(dash.includes('security/revoke-sessions') && dash.includes('secRevokeBtn'), 'Expected active session revoke button');
  assert.ok(dash.includes('dlgPop'), 'Expected dialog pop animation');
  assert.ok(!/MOHAMMAD EUNUS|Eunus Uddin/i.test(dash), 'Dashboard must not contain personal name');
  assert.ok(!/eunusuddin@gmail\.com|eunusctg@gmail\.com/i.test(dash), 'Dashboard must not expose personal emails');
  assert.ok(!/Open-source self-hosting for Android \(GPL-3\.0\)\./i.test(dash), 'Dashboard must not include GPL-3.0 footer text');
  assert.ok(!/Buy Me a Coffee/i.test(dash), 'Dashboard must not include Buy Me a Coffee link');
  const loginFooter = dash.match(/<footer class="login-footer"[\s\S]*?<\/footer>/)?.[0] || '';
  const pdFooter = dash.match(/<footer class="pd-footer"[\s\S]*?<\/footer>/)?.[0] || '';
  assert.ok(loginFooter && pdFooter, 'Expected both login-footer and pd-footer elements');
  assert.ok(!/github|buy\s*me\s*a\s*coffee|gpl-3\.0/i.test(loginFooter), 'Sign-in footer must not include GitHub, Buy Me a Coffee, or GPL-3.0');
  assert.ok(!/github|buy\s*me\s*a\s*coffee|gpl-3\.0/i.test(pdFooter), 'Dashboard footer must not include GitHub, Buy Me a Coffee, or GPL-3.0');
  assert.ok(!dash.includes('login-footer-links') && !dash.includes('pd-footer-links'), 'Unused footer link containers should be removed');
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
  for (const id of ['apache-answer', 'halo', 'wikijs', 'owncast', 'vikunja', 'trilium', 'wallabag', 'nocodb']) {
    assert.ok(appsJson.some(a => a.id === id), `Missing new module ${id}`);
  }
  const discourse = appsJson.find(a => a.id === 'discourse');
  assert.equal(discourse.connection.usernameFile, '@data/discourse/.homedroid-username');
  const srvScript = discourse.services.find(s => s.name === 'server').run.join('\n');
  assert.ok(srvScript.includes('HAS_MAIL_ENV'), 'Discourse must leave email/SMTP unlocked unless .homedroid-mail.env exists');
  assert.ok(srvScript.includes('skip_email_validation'), 'Discourse must disable admin email verification');
  assert.ok(!srvScript.includes('DISCOURSE_REDIS_HOST:+'), 'No stray nested interpolation typo');
});
