'use strict';

process.env.ENV_FILE = '/nonexistent';
process.env.JWT_SECRET = 'test-jwt-secret-with-at-least-32-characters';
process.env.DATA_ENC_KEY = 'a'.repeat(64);
process.env.RELEASE_REGISTRATION_TOKEN = 'test-release-token-with-at-least-32-characters';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb } = require('../src/db');
openDb(':memory:');
const { createServer } = require('../src/app');

let server;
let base;
const payload = {
  version: '4.3.3',
  version_code: 99,
  universal_url: 'https://github.com/rahmanimilad2-star/xnet/releases/download/v4.3.3/XNET-Stable-4.3.3.apk',
  sha256: 'b'.repeat(64),
  size_bytes: 57774682,
  notes: 'حتماً بروزرسانی کنید؛ نسخه‌های قبلی از کار می‌افتن.',
  mandatory: true,
};

async function call(method, path, { body, token } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token) headers.Authorization = `Bearer ${token}`;
  const response = await fetch(base + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return { status: response.status, body: await response.json() };
}

test.before(async () => {
  server = createServer({ log: () => {} });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});
test.after(() => server.close());

test('release registration requires the dedicated token', async () => {
  assert.equal((await call('POST', '/api/internal/app-release', { body: payload })).status, 401);
  assert.equal((await call('POST', '/api/internal/app-release', {
    body: payload,
    token: 'wrong-token-with-at-least-32-characters',
  })).status, 401);
});

test('CI registers final universal release for app update', async () => {
  const registered = await call('POST', '/api/internal/app-release', {
    body: payload,
    token: process.env.RELEASE_REGISTRATION_TOKEN,
  });
  assert.equal(registered.status, 200, JSON.stringify(registered.body));
  assert.equal(registered.body.latest_version, '4.3.3');
  assert.equal(registered.body.latest_version_code, 99);
  assert.equal(registered.body.mandatory, true);

  const version = await call('GET', '/api/v1/app-version');
  assert.equal(version.body.latest_version, '4.3.3');
  assert.equal(version.body.latest_version_code, 99);
  assert.equal(version.body.mandatory, true);
  assert.deepEqual(version.body.universal, {
    url: payload.universal_url,
    sha256: payload.sha256,
    size_bytes: payload.size_bytes,
  });
  // Only universal is delivered; legacy lite consumers receive the same APK.
  assert.deepEqual(version.body.lite, version.body.universal);
  assert.equal(version.body.notes, payload.notes);
});

test('same release is idempotent and downgrade is rejected', async () => {
  const again = await call('POST', '/api/internal/app-release', {
    body: payload,
    token: process.env.RELEASE_REGISTRATION_TOKEN,
  });
  assert.equal(again.status, 200);

  const downgrade = await call('POST', '/api/internal/app-release', {
    body: { ...payload, version: '4.3.2', version_code: 98 },
    token: process.env.RELEASE_REGISTRATION_TOKEN,
  });
  assert.equal(downgrade.status, 409);

  const invalid = await call('POST', '/api/internal/app-release', {
    body: { ...payload, version_code: 100, sha256: 'bad' },
    token: process.env.RELEASE_REGISTRATION_TOKEN,
  });
  assert.equal(invalid.status, 400);
});
