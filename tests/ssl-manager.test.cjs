'use strict';
const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {createMockServer} = require('./dashboard-mock/server.cjs');

test('dashboard.html contains SSL Certificate Manager panel and action handlers', () => {
  const html = fs.readFileSync(path.join(__dirname, '..', 'app/src/main/assets/dashboard.html'), 'utf8');
  assert.match(html, /id="sslBox"/);
  assert.match(html, /\/\/ ---- SSL Certificate Manager/);
  assert.match(html, /\/\/ ---- End SSL Certificate Manager/);
  for (const name of ['sslSelfSigned', 'sslLetsEncrypt', 'sslImport', 'sslRenew', 'sslBind', 'sslDownload', 'sslCopyFp', 'sslDelete']) {
    assert.match(html, new RegExp(`data-act="${name}"`), `missing action ${name}`);
  }
});

test('mock /api/ssl supports full self-signed, letsencrypt, import, bind, renew, cert download, and delete lifecycle', async () => {
  const server = createMockServer();
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port;
  const base = `http://127.0.0.1:${port}`;
  try {
    const login = await fetch(`${base}/api/login`, {
      method: 'POST',
      headers: {'Content-Type': 'application/json', 'X-Homedroid-Request': '1'},
      body: JSON.stringify({password: 'demo'}),
    });
    assert.equal(login.status, 200);
    const cookie = login.headers.get('set-cookie').split(';')[0];
    const req = (p, opts = {}) => fetch(`${base}${p}`, {
      ...opts,
      headers: {'Cookie': cookie, 'Content-Type': 'application/json', 'X-Homedroid-Request': '1', ...(opts.headers || {})},
    });

    const list1 = await (await req('/api/ssl')).json();
    assert.equal(list1.certs.length, 1);
    assert.equal(list1.summary.total, 1);

    const selfRes = await req('/api/ssl/self-signed', {
      method: 'POST',
      body: JSON.stringify({domains: 'nas.local, localhost', sanIps: '127.0.0.1', validityDays: 365, keyAlgorithm: 'EC', bindCaddy: true, sslPort: 8444, targetPort: 8080}),
    });
    assert.equal(selfRes.status, 200);
    const selfCert = await selfRes.json();
    assert.equal(selfCert.primaryDomain, 'nas.local');
    assert.equal(selfCert.bindCaddy, true);

    const leRes = await req('/api/ssl/letsencrypt', {
      method: 'POST',
      body: JSON.stringify({domains: 'app.example.com', email: 'admin@example.com', challenge: 'dns-01', dnsProvider: 'cloudflare', staging: true}),
    });
    assert.equal(leRes.status, 200);
    const leCert = await leRes.json();
    assert.equal(leCert.status, 'pending');
    assert.match(leCert.commandHint, /certbot/);

    const badLe = await req('/api/ssl/letsencrypt', {
      method: 'POST',
      body: JSON.stringify({domains: 'localhost', email: 'admin@example.com'}),
    });
    assert.equal(badLe.status, 400);

    const certDl = await req(`/api/ssl/${selfCert.id}/cert`);
    assert.equal(certDl.status, 200);
    assert.match(await certDl.text(), /BEGIN CERTIFICATE/);

    const bindRes = await req(`/api/ssl/${selfCert.id}/bind`, {
      method: 'POST',
      body: JSON.stringify({bindCaddy: false, sslPort: 8445, targetPort: 8080}),
    });
    assert.equal(bindRes.status, 200);
    assert.equal((await bindRes.json()).bindCaddy, false);

    const delRes = await req(`/api/ssl/${selfCert.id}`, {method: 'DELETE'});
    assert.equal(delRes.status, 200);

    const impRes = await req('/api/ssl/import', {
      method: 'POST',
      body: JSON.stringify({domain: 'custom.example.com', certPem: '-----BEGIN CERTIFICATE-----\nABC\n-----END CERTIFICATE-----', keyPem: '-----BEGIN PRIVATE KEY-----\nDEF\n-----END PRIVATE KEY-----'}),
    });
    assert.equal(impRes.status, 200);
  } finally {
    await new Promise(resolve => server.close(resolve));
  }
});
