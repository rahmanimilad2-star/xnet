'use strict';

process.env.JWT_SECRET = 'test_secret_'.padEnd(64, 'x');
process.env.DATA_ENC_KEY = 'a'.repeat(64);
process.env.ENV_FILE = '/nonexistent';
process.env.STATS_INTERVAL_SECONDS = '0';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');

const sec = require('../src/security');
const { createServer } = require('../src/app');

let server;
let base;
let adminCookie;
const testKey = 'pg-test-key-never-return-this';
const originalFetch = global.fetch;

async function call(method, path, { body, cookie = adminCookie } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (cookie) {
    headers.Cookie = cookie;
    headers['X-Requested-With'] = 'panel';
  }

  const response = await originalFetch(`${base}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });

  const text = await response.text();
  let json;
  try { json = JSON.parse(text); } catch { json = text; }
  return { status: response.status, body: json };
}

test.before(async () => {
  getDb().prepare(
    'INSERT INTO admins(username,password_hash,created_at) VALUES (?,?,?)'
  ).run('admin', sec.hashPassword('TestAdminPass123!'), Date.now());

  server = createServer({ log: () => {} });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;

  const login = await call('POST', '/api/admin/login', {
    cookie: null,
    body: { username: 'admin', password: 'TestAdminPass123!' },
  });
  assert.equal(login.status, 200);

  const response = await originalFetch(`${base}/api/admin/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username: 'admin',
      password: 'TestAdminPass123!',
    }),
  });
  assert.equal(response.status, 200);
  adminCookie = response.headers.get('set-cookie').split(';')[0];
});

test.after(() => {
  global.fetch = originalFetch;
  if (server) server.close();
});

test('PasarGuard management routes require admin authentication', async () => {
  for (const [method, path] of [
    ['GET', '/api/admin/pasarguard/status'],
    ['GET', '/api/admin/pasarguard/users'],
    ['GET', '/api/admin/pasarguard/mappings'],
    ['POST', '/api/admin/pasarguard/sync'],
  ]) {
    const response = await call(method, path, { cookie: null });
    assert.equal(response.status, 401, `${method} ${path}`);
  }
});

test('PasarGuard settings encrypt the key and never return it', async () => {
  global.fetch = async (input, options = {}) => {
    const url = String(input);
    if (url.startsWith('https://pg-test.example/api/users')) {
      assert.equal(options.method, 'GET');
      assert.equal(options.headers['X-Api-Key'], testKey);
      return new Response(JSON.stringify({ users: [] }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      });
    }
    return originalFetch(input, options);
  };

  const saved = await call('PUT', '/api/admin/pasarguard/settings', {
    body: {
      base_url: 'https://pg-test.example',
      api_key: testKey,
    },
  });

  assert.equal(saved.status, 200);
  assert.equal(saved.body.configured, true);
  assert.equal(JSON.stringify(saved.body).includes(testKey), false);

  const stored = getDb().prepare(
    'SELECT base_url,api_key_enc FROM pasarguard_settings WHERE id=1'
  ).get();

  assert.equal(stored.base_url, 'https://pg-test.example');
  assert.notEqual(stored.api_key_enc, testKey);
  assert.equal(sec.decryptSecret(stored.api_key_enc), testKey);

  const status = await call('GET', '/api/admin/pasarguard/status');
  assert.equal(status.status, 200);
  assert.equal(status.body.configured, true);
  assert.equal(JSON.stringify(status.body).includes(testKey), false);

  const users = await call('GET', '/api/admin/pasarguard/users');
  assert.equal(users.status, 200);
  assert.deepEqual(users.body.users, []);
  assert.equal(JSON.stringify(users.body).includes(testKey), false);
});
