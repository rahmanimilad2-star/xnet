'use strict';

process.env.JWT_SECRET = 'test_secret_'.padEnd(64, 'x');
process.env.DATA_ENC_KEY = 'a'.repeat(64);
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');

openDb(':memory:');

const { hashPassword } = require('../src/security');
const { accountView } = require('../src/services');

const now = Date.now();
const db = getDb();

function makeUser(username, overrides = {}) {
  const result = db.prepare(`
    INSERT INTO users
      (username, password_hash, status, quota_bytes, expires_at,
       created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(
    username,
    hashPassword('TestPass123!'),
    overrides.status || 'active',
    overrides.quota_bytes ?? 10 * 1024 ** 3,
    overrides.expires_at ?? now + 10 * 86400000,
    now,
    now
  );

  return db.prepare('SELECT * FROM users WHERE id=?').get(Number(result.lastInsertRowid));
}

test('mapped account uses PasarGuard stats without changing local status', () => {
  const user = makeUser('mapped-active');
  const externalId = 'pg-test-123';

  db.prepare(`
    INSERT INTO pasarguard_mappings
      (user_id, pasarguard_user_id, created_at, updated_at)
    VALUES (?, ?, ?, ?)
  `).run(user.id, externalId, now, now);

  db.prepare(`
    INSERT INTO pasarguard_usage
      (user_id, pasarguard_user_id, status, data_limit_bytes,
       used_traffic_bytes, expire_at, synced_at)
    VALUES (?, ?, ?, ?, ?, ?, ?)
  `).run(user.id, externalId, 'active', 10 * 1024 ** 3,
    3 * 1024 ** 3, now + 5 * 86400000, now);

  const account = accountView(user, { admin: true });

  assert.equal(account.status, 'ACTIVE');
  assert.equal(account.usage_known, true);
  assert.equal(account.used_bytes, 3 * 1024 ** 3);
  assert.equal(account.quota_bytes, 10 * 1024 ** 3);
  assert.equal(account.remaining_bytes, 7 * 1024 ** 3);
  assert.equal(account.upload_bytes, null);
  assert.equal(account.download_bytes, null);
  assert.equal(account.days_left, 5);
});

test('mapped account without a matching cache never reports fabricated zero usage', () => {
  const user = makeUser('mapped-no-cache');

  db.prepare(`
    INSERT INTO pasarguard_mappings
      (user_id, pasarguard_user_id, created_at, updated_at)
    VALUES (?, ?, ?, ?)
  `).run(user.id, 'pg-missing-cache', now, now);

  const account = accountView(user, { admin: true });

  assert.equal(account.status, 'ACTIVE');
  assert.equal(account.usage_known, false);
  assert.equal(account.used_bytes, null);
  assert.equal(account.quota_bytes, null);
  assert.equal(account.remaining_bytes, null);
  assert.equal(account.expires_at, null);
  assert.equal(account.days_left, null);
});

test('unmapped account with no stored counters reports usage as unknown', () => {
  const user = makeUser('unmapped-local');
  const storedUser = db.prepare('SELECT * FROM users WHERE id=?').get(user.id);

  const account = accountView(storedUser, { admin: true });

  assert.equal(account.status, 'ACTIVE');
  assert.equal(account.usage_known, false);
  assert.equal(account.used_bytes, 0);
  assert.equal(account.quota_bytes, 10 * 1024 ** 3);
  assert.equal(account.remaining_bytes, 10 * 1024 ** 3);
  assert.equal(account.upload_bytes, 0);
  assert.equal(account.download_bytes, 0);
});

test('user account view exposes only volume usage, without expiry or days', () => {
  const user = makeUser('user-safe-view');
  const stored = db.prepare('SELECT * FROM users WHERE id=?').get(user.id);
  const account = accountView(stored);
  assert.equal(account.status, 'ACTIVE');
  for (const k of ['quota_bytes','used_bytes','remaining_bytes','expires_at','days_left']) assert.equal(k in account, false, k);
  assert.equal(account.subscription_userinfo, null);
  assert.deepEqual(account.volume_usage, { known: false, total_bytes: null, used_bytes: null, remaining_bytes: null, unlimited: false, source: 'panel' });
});


test('mapped user account view exposes PasarGuard volume without expiry', () => {
  const user = db.prepare("SELECT * FROM users WHERE username='mapped-active'").get();
  const account = accountView(user);
  assert.deepEqual(account.volume_usage, {
    known: true, total_bytes: 10 * 1024 ** 3, used_bytes: 3 * 1024 ** 3,
    remaining_bytes: 7 * 1024 ** 3, unlimited: false, source: 'pasarguard',
  });
  assert.equal('expires_at' in account, false);
  assert.equal('days_left' in account, false);
});
