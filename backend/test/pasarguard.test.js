'use strict';

process.env.DATA_ENC_KEY = 'a'.repeat(64);
process.env.JWT_SECRET = 'test_secret_'.padEnd(64, 'x');
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb } = require('../src/db');

openDb(':memory:');

const { normalizeBaseUrl, safeExternalUser } = require('../src/pasarguard');

test('PasarGuard URL accepts HTTPS origin only', () => {
  assert.equal(
    normalizeBaseUrl('https://example.com/'),
    'https://example.com'
  );

  for (const url of [
    'http://example.com',
    'https://user:pass@example.com',
    'https://example.com/path',
    'https://example.com/?token=x',
    'not-a-url',
  ]) {
    assert.throws(() => normalizeBaseUrl(url), undefined, url);
  }
});

test('PasarGuard user data accepts valid byte counts and expiry', () => {
  const user = safeExternalUser({
    id: 123,
    status: 'active',
    data_limit: 10737418240,
    used_traffic: 2048,
    expire: '2026-11-13T17:49:08Z',
  });

  assert.equal(user.id, '123');
  assert.equal(user.data_limit_bytes, 10737418240);
  assert.equal(user.used_traffic_bytes, 2048);
  assert.equal(user.expire_at, Date.parse('2026-11-13T17:49:08Z'));
  assert.equal(user.status, 'active');
  assert.equal(Object.hasOwn(user, 'username'), false);
});

test('PasarGuard treats null data_limit as unlimited', () => {
  const user = safeExternalUser({
    id: 123,
    status: 'active',
    data_limit: null,
    used_traffic: 2048,
    expire: null,
  });
  assert.equal(user.data_limit_bytes, 0);
  assert.equal(user.used_traffic_bytes, 2048);
});

test('PasarGuard user data rejects invalid IDs, byte counts and dates', () => {
  for (const raw of [
    { id: '', data_limit: 10, used_traffic: 0 },
    { id: 1, data_limit: -1, used_traffic: 0 },
    { id: 1, data_limit: 10, used_traffic: -1 },
    { id: 1, data_limit: 1.5, used_traffic: 0 },
    { id: 1, data_limit: 10, used_traffic: 0, expire: 'not-a-date' },
  ]) {
    assert.throws(() => safeExternalUser(raw));
  }
});
