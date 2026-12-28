'use strict';
process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = 'test-secret-provider-health';
process.env.DATA_ENC_KEY = 'b'.repeat(64);
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');
const { hashPassword, encryptSecret } = require('../src/security');
const { createServer } = require('../src/app');
const subs = require('../src/subscriptions');
const providerHealth = require('../src/provider-health');
const stats = require('../src/stats');

const link = (n) => `vless://a3482e88-686a-4a58-8126-99c9df64b7b${n}@nl${n}.example.com:443?type=ws&security=tls&sni=nl${n}.example.com&path=%2Fws#NL-${n}`;
const LINKS = [link(1), link(2), link(3), link(4)];

let base, app, cookie, freeSrv, freeBody = LINKS.join('\n');

async function call(method, path, body) {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const r = await fetch(base + path, {
    method, headers, body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  return { status: r.status, body: await r.json() };
}

test.before(async () => {
  const db = getDb();
  const now = Date.now();
  db.prepare('INSERT INTO admins(username,password_hash,created_at) VALUES (?,?,?)')
    .run('admin', hashPassword('AdminPass123!'), now);
  app = createServer({ log: () => {} });
  await new Promise((r) => app.listen(0, '127.0.0.1', r));
  base = `http://127.0.0.1:${app.address().port}`;
  const login = await fetch(`${base}/api/admin/login`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'AdminPass123!' }),
  });
  cookie = login.headers.get('set-cookie').split(';')[0];
  freeSrv = http.createServer((req, res) => {
    res.writeHead(200, { 'Content-Type': 'text/plain' });
    res.end(freeBody);
  });
  await new Promise((r) => freeSrv.listen(0, '127.0.0.1', r));
});
test.after(() => { app.close(); freeSrv.close(); });

test('provider errors are categorized and never store secrets or bodies', () => {
  const secret = 'super-secret-api-key-value';
  const health = providerHealth.recordFailure('guard', new Error(`Guard API HTTP 401 ${secret} {"detail":"x"}`));
  assert.equal(health.last_error_kind, 'auth');
  assert.equal(health.last_http_status, 401);
  assert.ok(!health.last_error.includes(secret));
  assert.ok(!JSON.stringify(health).includes(secret));
  const ok = providerHealth.recordSuccess('guard');
  assert.equal(ok.last_error, null);
  assert.equal(ok.consecutive_failures, 0);
  assert.ok(ok.last_success_at);
});

test('severe subscription drop keeps cached configs; explicit force applies', async () => {
  const db = getDb();
  const now = Date.now();
  const id = Number(db.prepare(`INSERT INTO subscriptions
    (name,url,scope,user_ids,group_ids,enabled,created_at,updated_at)
    VALUES ('drop-test','https://example.com/sub','users','[]','[]',1,?,?)`).run(now, now).lastInsertRowid);
  const sub = db.prepare('SELECT * FROM subscriptions WHERE id=?').get(id);

  let r = await subs.refreshSubscription(sub, async () => LINKS.join('\n'));
  assert.equal(r.ok, true);
  assert.equal(db.prepare('SELECT COUNT(*) n FROM configs WHERE subscription_id=?').get(id).n, 4);

  r = await subs.refreshSubscription(sub, async () => LINKS[0]);
  assert.equal(r.ok, false);
  assert.equal(r.code, 'SEVERE_CONFIG_DROP');
  assert.equal(db.prepare('SELECT COUNT(*) n FROM configs WHERE subscription_id=?').get(id).n, 4);
  const row = db.prepare('SELECT * FROM subscriptions WHERE id=?').get(id);
  assert.match(row.last_error, /افت غیرعادی/);
  assert.equal(row.consecutive_failures, 1);
  assert.ok(row.last_success_at);

  r = await subs.refreshSubscription(sub, async () => LINKS[0], { force: true });
  assert.equal(r.ok, true);
  assert.equal(db.prepare('SELECT COUNT(*) n FROM configs WHERE subscription_id=?').get(id).n, 1);
});

test('dashboard health lists zero-config users and errored subscriptions honestly', async () => {
  const db = getDb();
  const now = Date.now();
  const zeroId = Number(db.prepare(`INSERT INTO users
    (username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES ('zero-user','x','active',0,?,'paid',?,?)`).run(now + 86400000, now, now).lastInsertRowid);
  const freeZeroId = Number(db.prepare(`INSERT INTO users
    (username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES ('free-zero','x','active',0,?,'free',?,?)`).run(now + 86400000, now, now).lastInsertRowid);

  const r = await call('GET', '/api/admin/dashboard');
  assert.equal(r.status, 200, JSON.stringify(r.body));
  const ids = r.body.health.zero_config_users.map((u) => u.id);
  assert.ok(ids.includes(zeroId));
  assert.ok(ids.includes(freeZeroId));
  assert.ok(r.body.health.errored_subscription_count >= 0);
  assert.ok(r.body.configs.healthy_enabled <= r.body.configs.enabled);
  assert.ok('guard' in r.body.health.providers);
  assert.ok('pasarguard' in r.body.health.providers);
});

test('free access severe drop keeps pool configs; force sync applies', async () => {
  const url = `http://127.0.0.1:${freeSrv.address().port}/free`;
  const add = await call('POST', '/api/admin/free-access/sources', { name: 'free-drop', url });
  assert.equal(add.status, 200, JSON.stringify(add.body));
  assert.equal(add.body.count, 4);
  const id = add.body.id;

  freeBody = LINKS[0];
  const dropped = await call('POST', `/api/admin/free-access/sources/${id}/sync`, {});
  assert.equal(dropped.status, 400);
  assert.match(dropped.body.error.message, /افت غیرعادی/);
  assert.equal(getDb().prepare(
    'SELECT COUNT(*) n FROM free_access_pool_configs WHERE source_id=? AND enabled=1'
  ).get(id).n, 4);

  const forced = await call('POST', `/api/admin/free-access/sources/${id}/sync`, { force: true });
  assert.equal(forced.status, 200, JSON.stringify(forced.body));
  assert.equal(getDb().prepare(
    'SELECT COUNT(*) n FROM free_access_pool_configs WHERE source_id=? AND enabled=1'
  ).get(id).n, 1);
});

test('periodic provider sync records Guard failure safely without crashing', async () => {
  const db = getDb();
  db.prepare(`INSERT INTO guard_settings(id,base_url,api_key_enc,updated_at) VALUES (1,?,?,?)
    ON CONFLICT(id) DO UPDATE SET base_url=excluded.base_url,api_key_enc=excluded.api_key_enc,updated_at=excluded.updated_at`)
    .run('https://127.0.0.1:9', encryptSecret('guard-key-must-not-leak'), Date.now());
  const result = await stats.syncAll(() => {});
  assert.equal(result.skipped, false);
  assert.ok(result.errors.some((e) => e.provider === 'guard'));
  const health = providerHealth.getHealth('guard');
  assert.ok(health.last_error);
  assert.ok(health.last_checked_at);
  assert.ok(!JSON.stringify(result).includes('guard-key-must-not-leak'));
  const status = await call('GET', '/api/admin/guard/status');
  assert.equal(status.status, 200);
  assert.ok(status.body.health.last_error);
  assert.ok(!JSON.stringify(status.body).includes('guard-key-must-not-leak'));
});
