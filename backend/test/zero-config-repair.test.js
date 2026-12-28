'use strict';
process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = 'test-secret-zero-config';
process.env.DATA_ENC_KEY = 'c'.repeat(64);
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');
const { hashPassword } = require('../src/security');
const { createServer } = require('../src/app');
const repair = require('../src/zero-config-repair');

const LINK = 'vless://a3482e88-686a-4a58-8126-99c9df64b7b1@nl1.example.com:443?type=ws&security=tls&sni=nl1.example.com&path=%2Fws#NL-1';
let base, app, cookie;

async function call(method, path, body) {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const r = await fetch(base + path, {
    method, headers, body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  return { status: r.status, body: await r.json() };
}

function insertUser(username, accountType, expiresAt, quotaBytes = 20 * 1024 ** 3) {
  const now = Date.now();
  return Number(getDb().prepare(`INSERT INTO users
    (username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES (?,'x','active',?,?,?, ?,?)`)
    .run(username, quotaBytes, expiresAt, accountType, now, now).lastInsertRowid);
}

test.before(async () => {
  const db = getDb();
  const now = Date.now();
  db.prepare('INSERT INTO admins(username,password_hash,created_at) VALUES (?,?,?)')
    .run('admin', hashPassword('AdminPass123!'), now);
  const sourceId = Number(db.prepare(`INSERT INTO free_access_sources
    (name,url,enabled,config_count,created_at,updated_at)
    VALUES ('free-source','https://example.com/free',1,1,?,?)`).run(now, now).lastInsertRowid);
  db.prepare(`INSERT INTO free_access_pool_configs
    (name,country,link,protocol,capacity,enabled,source_id,source_key,created_at,updated_at)
    VALUES ('NL Free','NL',?,'vless',1,1,?,'free-key',?,?)`).run(LINK, sourceId, now, now);
  app = createServer({ log: () => {} });
  await new Promise((r) => app.listen(0, '127.0.0.1', r));
  base = `http://127.0.0.1:${app.address().port}`;
  const login = await fetch(`${base}/api/admin/login`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'AdminPass123!' }),
  });
  cookie = login.headers.get('set-cookie').split(';')[0];
});
test.after(() => app.close());

test('free expired and missing assignments are repaired idempotently without changing account terms', () => {
  const db = getDb();
  const now = Date.now();
  const userExpiry = now + 40 * 86400000;
  const expiredId = insertUser('free-expired-assignment', 'free', userExpiry);
  const pool = db.prepare('SELECT * FROM free_access_pool_configs LIMIT 1').get();
  db.prepare(`INSERT INTO free_access_pool_assignments
    (user_id,pool_config_id,config_name,country,link,protocol,assigned_at,expires_at)
    VALUES (?,?,?,?,?,?,?,?)`).run(
    expiredId, pool.id, pool.name, pool.country, pool.link, pool.protocol,
    now - 8 * 86400000, now - 1000
  );
  const missingId = insertUser('free-missing-assignment', 'free', userExpiry);

  const before = repair.listZeroConfigUsers(now).map((u) => u.id);
  assert.ok(before.includes(expiredId));
  assert.ok(before.includes(missingId));

  const result = repair.repairAll({ now });
  assert.equal(result.repaired, 2);
  assert.equal(result.remaining, 0);
  for (const id of [expiredId, missingId]) {
    const user = db.prepare('SELECT * FROM users WHERE id=?').get(id);
    assert.equal(user.expires_at, userExpiry);
    assert.equal(user.quota_bytes, 20 * 1024 ** 3);
    assert.equal(db.prepare(
      'SELECT COUNT(*) n FROM free_access_pool_assignments WHERE user_id=?'
    ).get(id).n, 1);
    assert.ok(db.prepare(
      'SELECT expires_at FROM free_access_pool_assignments WHERE user_id=?'
    ).get(id).expires_at > now);
    assert.equal(repair.effectiveConfigState(user, now).count, 1);
  }

  const again = repair.repairUser(expiredId, { now });
  assert.equal(again.repaired, false);
  assert.equal(again.reason, 'already_has_configs');
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM free_access_pool_assignments WHERE user_id=?'
  ).get(expiredId).n, 1);
});

test('paid repair restores only its assigned subscription links and never uses free pool', () => {
  const db = getDb();
  const now = Date.now();
  const paidId = insertUser('paid-missing-link', 'paid', now + 30 * 86400000);
  const subId = Number(db.prepare(`INSERT INTO subscriptions
    (name,url,scope,user_ids,group_ids,enabled,created_at,updated_at)
    VALUES ('paid-sub','https://example.com/paid','users',?,'[]',1,?,?)`)
    .run(JSON.stringify([paidId]), now, now).lastInsertRowid);
  const configId = Number(db.prepare(`INSERT INTO configs
    (name,country,link,protocol,enabled,priority,scope,subscription_id,source,created_at,updated_at)
    VALUES ('Paid NL','NL',?,'vless',1,100,'users',?,'subscription',?,?)`)
    .run(LINK, subId, now, now).lastInsertRowid);

  const result = repair.repairUser(paidId, { now });
  assert.equal(result.repaired, true);
  assert.equal(result.restored_links, 1);
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM config_users WHERE config_id=? AND user_id=?'
  ).get(configId, paidId).n, 1);
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM free_access_pool_assignments WHERE user_id=?'
  ).get(paidId).n, 0);

  const again = repair.repairUser(paidId, { now });
  assert.equal(again.reason, 'already_has_configs');
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM config_users WHERE config_id=? AND user_id=?'
  ).get(configId, paidId).n, 1);

  const unassignedId = insertUser('paid-no-source', 'paid', now + 30 * 86400000);
  const unassigned = repair.repairUser(unassignedId, { now });
  assert.equal(unassigned.repaired, false);
  assert.equal(unassigned.reason, 'paid_no_assignment');
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM free_access_pool_assignments WHERE user_id=?'
  ).get(unassignedId).n, 0);
});

test('health separates paid/free zero-config counts and manual endpoint repairs free user', async () => {
  const now = Date.now();
  const freeId = insertUser('free-manual-repair', 'free', now + 20 * 86400000);
  const dashboard = await call('GET', '/api/admin/dashboard');
  assert.equal(dashboard.status, 200, JSON.stringify(dashboard.body));
  assert.ok(dashboard.body.health.zero_config_free_count >= 1);
  assert.ok(dashboard.body.health.zero_config_paid_count >= 1);
  assert.equal(
    dashboard.body.health.zero_config_count,
    dashboard.body.health.zero_config_free_count + dashboard.body.health.zero_config_paid_count
  );
  assert.ok(dashboard.body.health.zero_config_users.some(
    (u) => u.id === freeId && u.account_type === 'free' && u.reason === 'free_assignment_missing'
  ));

  const repaired = await call('POST', `/api/admin/users/${freeId}/repair-configs`, {});
  assert.equal(repaired.status, 200, JSON.stringify(repaired.body));
  assert.equal(repaired.body.repaired, true);
  assert.equal(repaired.body.user.allowed_config_count, 1);
});

test('expired free account is not repaired or extended', () => {
  const db = getDb();
  const now = Date.now();
  const expiredId = insertUser('free-account-expired', 'free', now - 1000);
  const result = repair.repairUser(expiredId, { now });
  assert.equal(result.repaired, false);
  assert.equal(result.reason, 'user_not_active');
  assert.equal(db.prepare('SELECT expires_at FROM users WHERE id=?').get(expiredId).expires_at, now - 1000);
  assert.equal(db.prepare(
    'SELECT COUNT(*) n FROM free_access_pool_assignments WHERE user_id=?'
  ).get(expiredId).n, 0);
});
