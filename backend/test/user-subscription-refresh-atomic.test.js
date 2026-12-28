'use strict';
process.env.JWT_SECRET = 'atomic_sub_test_secret_'.padEnd(64, 's');
process.env.DATA_ENC_KEY = 'f'.repeat(64);
process.env.STATS_INTERVAL_SECONDS = '0';
process.env.SUBSCRIPTION_REFRESH_MINUTES = '0';
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');
const subs = require('../src/subscriptions');
const { refreshUser } = require('../src/user-subscription-refresh');

const linkA = 'vless://a3482e88-686a-4a58-8126-99c9df64b7bf@a.example.com:443?type=ws&security=tls&sni=a.example.com&path=%2Fws#A';
const linkB = 'trojan://pw123@b.example.com:443?security=tls&type=tcp&sni=b.example.com#B';
const db = getDb();
let userId;
let subIds = [];

test.before(() => {
  const now = Date.now();
  userId = Number(db.prepare(`INSERT INTO users(username,password_hash,created_at,updated_at)
    VALUES ('atomic-user','unused',?,?)`).run(now, now).lastInsertRowid);
  for (let i = 0; i < 2; i++) {
    const id = Number(db.prepare(`INSERT INTO subscriptions
      (name,url,scope,user_ids,group_ids,enabled,created_at,updated_at)
      VALUES (?,?, 'users', ?, '[]', 1, ?, ?)`)
      .run(`sub-${i + 1}`, `https://sub-${i + 1}.example.test/list`, JSON.stringify([userId]), now, now).lastInsertRowid);
    subIds.push(id);
    db.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,subscription_id,source,created_at,updated_at)
      VALUES (?,?,?,?,1,10,'users',?,'subscription',?,?)`)
      .run(`old-${i + 1}`, '', `vless://old-${i + 1}@old.example.com:443?type=tcp#old`, 'vless', id, now, now);
  }
});

test('multi-subscription refresh rolls back every config and usage update if one apply fails', async () => {
  const originalFetch = subs.fetchText;
  const originalApply = subs.applyParsedSubscription;
  subs.fetchText = async (url) => ({
    body: url.includes('sub-1') ? linkA : linkB,
    userinfo: 'upload=10; download=20; total=1000; expire=0',
  });
  let applied = 0;
  subs.applyParsedSubscription = (...args) => {
    applied++;
    const result = originalApply(...args);
    if (applied === 2) throw new Error('forced second-subscription failure');
    return result;
  };

  try {
    await assert.rejects(() => refreshUser(userId, () => {}), /forced second-subscription failure/);
    const rows = db.prepare('SELECT subscription_id, name FROM configs ORDER BY subscription_id').all();
    assert.deepEqual(rows.map((row) => ({ subscription_id: row.subscription_id, name: row.name })), [
      { subscription_id: subIds[0], name: 'old-1' },
      { subscription_id: subIds[1], name: 'old-2' },
    ]);
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM subscription_userinfo').get().n, 0);
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM configs WHERE name IN (\'A\',\'B\')').get().n, 0);
  } finally {
    subs.fetchText = originalFetch;
    subs.applyParsedSubscription = originalApply;
  }
});

test('multi-subscription refresh commits all config and usage updates together', async () => {
  const originalFetch = subs.fetchText;
  subs.fetchText = async (url) => ({
    body: url.includes('sub-1') ? linkA : linkB,
    userinfo: 'upload=10; download=20; total=1000; expire=0',
  });
  try {
    const result = await refreshUser(userId, () => {});
    assert.deepEqual(result, { ok: true });
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM configs WHERE name IN (\'A\',\'B\')').get().n, 2);
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM subscription_userinfo').get().n, 2);
    assert.equal(db.prepare('SELECT COUNT(*) AS n FROM configs WHERE name LIKE \'old-%\'').get().n, 0);
  } finally {
    subs.fetchText = originalFetch;
  }
});
