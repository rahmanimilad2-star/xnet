'use strict';
process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = 'purchase-test-secret-0123456789abcdef';
process.env.DATA_ENC_KEY = 'c'.repeat(64);
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');
const { hashPassword } = require('../src/security');
const { createServer } = require('../src/app');
const settings = require('../src/settings');
const plans = require('../src/plans');

let base, app, cookie;
async function call(method, path, body, headers = {}) {
  const h = { ...headers };
  if (body !== undefined) h['Content-Type'] = 'application/json';
  const r = await fetch(base + path, { method, headers: h, body: body !== undefined ? JSON.stringify(body) : undefined });
  return { status: r.status, body: await r.json(), headers: r.headers };
}

test.before(async () => {
  const now = Date.now();
  getDb().prepare('INSERT INTO admins(username,password_hash,created_at) VALUES (?,?,?)').run('admin', hashPassword('AdminPass123!'), now);
  getDb().prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES (?,?, 'active',0,?,'paid',?,?)`).run('buyer', hashPassword('BuyerPass123!'), now + 86400000, now, now);
  app = createServer({ log: () => {} });
  await new Promise((r) => app.listen(0, '127.0.0.1', r));
  base = `http://127.0.0.1:${app.address().port}`;
  const login = await call('POST', '/api/admin/login', { username: 'admin', password: 'AdminPass123!' });
  cookie = login.headers.get('set-cookie').split(';')[0];
});
test.after(() => app.close());

test('public plans: 15k/GB pricing, unlimited hidden', async () => {
  const r = await call('GET', '/api/v1/plans');
  assert.equal(r.status, 200);
  assert.equal(r.body.price_per_gb_toman, 15000);
  assert.deepEqual(r.body.plans.map((p) => [p.quota_gb, p.duration_days, p.price_toman]),
    [[20, 30, 300000], [40, 30, 600000], [60, 60, 900000]]);
  assert.equal(r.body.plans.some((p) => p.unlimited), false);
  assert.equal(r.body.payment.method, 'card_to_card');
  assert.equal(r.body.payment.activation, 'manual_support');
  assert.equal(r.body.payment.support_telegram, '@rahmani208');
  assert.equal(r.body.payment.configured, false);
});

test('admin sets card/support; plans API exposes them; invalid card rejected', async () => {
  const bad = await call('PUT', '/api/admin/settings', { payment_card_number: '1234' }, { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(bad.status, 400);
  const ok = await call('PUT', '/api/admin/settings',
    { payment_card_number: '6037-0000-0000-0000', payment_card_holder: 'تست', support_telegram: 'rahmani208' },
    { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(ok.status, 200);
  const r = await call('GET', '/api/v1/plans');
  assert.equal(r.body.payment.card_number, '6037000000000000');
  assert.equal(r.body.payment.card_holder, 'تست');
  assert.equal(r.body.payment.configured, true);
  assert.throws(() => settings.update({ support_telegram: 'bad id!' }));
});

test('order intent requires user and records amount', async () => {
  const anon = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' });
  assert.equal(anon.status, 401);
  const login = await call('POST', '/api/v1/auth/login', { username: 'buyer', password: 'BuyerPass123!' });
  assert.equal(login.status, 200);
  const r = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb40-1m' }, { Authorization: `Bearer ${login.body.token}` });
  assert.equal(r.status, 200);
  assert.equal(r.body.order.amount_toman, 600000);
  assert.equal(r.body.order.status, 'pending_receipt');
  const missing = await call('POST', '/api/v1/orders/intent', { plan_id: 'unlimited' }, { Authorization: `Bearer ${login.body.token}` });
  assert.equal(missing.status, 404);
  assert.equal(plans.recentOrderIntents().length, 1);
});
