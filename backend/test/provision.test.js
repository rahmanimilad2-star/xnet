'use strict';
process.env.JWT_SECRET = 'independent_secret_'.padEnd(64, 'x');
process.env.DATA_ENC_KEY = 'd'.repeat(64);
process.env.STATS_INTERVAL_SECONDS = '0';
process.env.ENV_FILE = '/nonexistent';
const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');
const { hashPassword } = require('../src/security');
const { createServer } = require('../src/app');
const { syncAll } = require('../src/stats');
const GB = 1024 ** 3;
const VLESS = 'vless://a3482e88-686a-4a58-8126-99c9df64b7bf@nl.example.com:443?type=ws&security=tls&sni=nl.example.com&path=%2Fws&host=nl.example.com#NL-test';
let base, server, cookie, userId, token;
async function call(method, path, { body, auth } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (auth) headers.Authorization = `Bearer ${auth}`;
  else if (cookie) { headers.Cookie = cookie; headers['X-Requested-With'] = 'panel'; }
  const response = await fetch(base + path, { method, headers, body: body !== undefined ? JSON.stringify(body) : undefined });
  let bodyOut; try { bodyOut = await response.json(); } catch { bodyOut = null; }
  return { status: response.status, body: bodyOut, headers: response.headers };
}
test.before(async () => {
  getDb().prepare('INSERT INTO admins(username,password_hash,created_at) VALUES (?,?,?)').run('admin', hashPassword('AdminPass123!'), Date.now());
  server = createServer({ log: () => {} });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
  const login = await call('POST', '/api/admin/login', { body: { username: 'admin', password: 'AdminPass123!' } });
  assert.equal(login.status, 200);
  cookie = login.headers.get('set-cookie').split(';')[0];
});
test.after(() => { server.close(); });
test('legacy 3X-UI endpoints are unavailable without deleting old records', async () => {
  // Live server behavior: panel-management endpoints were removed entirely (404).
  let response = await call('GET', '/api/admin/servers');
  assert.equal(response.status, 404);
  response = await call('POST', '/api/admin/servers', { body: { name: 'legacy-server' } });
  assert.equal(response.status, 404);
  response = await call('GET', '/api/admin/servers/1/inbounds');
  assert.equal(response.status, 404);
});
test('user lifecycle does not provision or call 3X-UI', async () => {
  let response = await call('POST', '/api/admin/users', { body: { username: 'ali', password: 'alipass1', quota_gb: 1, days: 30 } });
  assert.equal(response.status, 201, JSON.stringify(response.body));
  userId = response.body.user.id;
  assert.deepEqual(response.body.provision, { created: [], errors: [], skipped: true });
  assert.deepEqual(response.body.user.xui_clients, []);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM user_clients WHERE user_id=?').get(userId).n, 0);
  assert.equal(getDb().prepare("SELECT COUNT(*) n FROM subscriptions WHERE scope='users'").get().n, 0);
  response = await call('POST', `/api/admin/users/${userId}/provision`);
  assert.equal(response.status, 404);
  response = await call('GET', `/api/admin/users/${userId}`);
  assert.equal(response.status, 200);
  assert.equal(response.body.user.usage_known, false);
  response = await call('POST', '/api/v1/auth/login', { body: { username: 'ali', password: 'alipass1' } });
  assert.equal(response.status, 200);
  token = response.body.token;
  assert.equal(response.body.account.usage_known, false);
  assert.equal('used_bytes' in response.body.account, false);
});
test('manual configs remain available to the app independently of 3X-UI', async () => {
  const created = await call('POST', '/api/admin/configs', { body: { link: VLESS, name: 'NL manual', scope: 'users', user_ids: [userId] } });
  assert.equal(created.status, 201, JSON.stringify(created.body));
  const response = await call('GET', '/api/v1/configs', { auth: token });
  assert.equal(response.status, 200);
  assert.equal(response.body.configs.length, 1);
  assert.equal(response.body.configs[0].outbound.protocol, 'vless');
});
test('local account controls and renew work without external provisioning', async () => {
  let response = await call('PUT', `/api/admin/users/${userId}`, { body: { status: 'blocked' } });
  assert.equal(response.status, 200);
  response = await call('GET', '/api/v1/configs', { auth: token });
  assert.equal(response.status, 403);
  assert.equal(response.body.error.code, 'BLOCKED');
  await call('PUT', `/api/admin/users/${userId}`, { body: { status: 'active' } });
  response = await call('POST', `/api/admin/users/${userId}/renew`, { body: { add_gb: 1, add_days: 5, reset_usage: true } });
  assert.equal(response.status, 200);
  assert.equal(response.body.user.quota_bytes, 2 * GB);
  assert.equal(response.body.user.used_bytes, 0);
  response = await call('GET', '/api/v1/configs', { auth: token });
  assert.equal(response.status, 200);
});
test('scheduled/manual stats sync only uses Guard and PasarGuard adapters', async () => {
  const result = await syncAll(() => {});
  assert.deepEqual(result.errors, []);
  assert.equal(result.providers.guard.configured, false);
  assert.equal(result.providers.pasarguard.configured, false);
  const response = await call('POST', '/api/admin/stats/sync');
  assert.equal(response.status, 200);
  assert.ok(response.body.providers);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM user_clients').get().n, 0);
});
test('deleting a user removes only XNET-owned records', async () => {
  const response = await call('DELETE', `/api/admin/users/${userId}`);
  assert.equal(response.status, 200);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM users WHERE id=?').get(userId).n, 0);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM configs').get().n, 1, 'manual config remains available for reassignment');
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM config_users WHERE user_id=?').get(userId).n, 0);
});
