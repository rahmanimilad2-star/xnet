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
  assert.deepEqual(r.body.custom_plan, { min_gb: 5, max_gb: 200, step_gb: 5, durations_days: [30, 60, 90] });
  assert.match(r.headers.get('cache-control'), /max-age=60/);
  const version = await call('GET', '/api/v1/app-version');
  assert.deepEqual([version.body.latest_version, version.body.latest_version_code], ['4.2.1', 87]);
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

test('custom order intent validates volume/duration and prices per GB', async () => {
  const now = Date.now();
  getDb().prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES (?,?, 'active',0,?,'paid',?,?)`).run('buyer2', hashPassword('BuyerPass123!'), now + 86400000, now, now);
  const login = await call('POST', '/api/v1/auth/login', { username: 'buyer2', password: 'BuyerPass123!' });
  assert.equal(login.status, 200, JSON.stringify(login.body));
  const auth = { Authorization: `Bearer ${login.body.token}` };
  const ok = await call('POST', '/api/v1/orders/intent', { quota_gb: 75, duration_days: 90 }, auth);
  assert.equal(ok.status, 200);
  assert.equal(ok.body.order.plan.id, 'custom-75gb-90d');
  assert.equal(ok.body.order.amount_toman, 75 * 15000);
  assert.equal(ok.body.order.plan.quota_gb, 75);
  assert.equal(ok.body.order.plan.duration_days, 90);
  for (const body of [
    { quota_gb: 4, duration_days: 30 },
    { quota_gb: 205, duration_days: 30 },
    { quota_gb: 12, duration_days: 30 },
    { quota_gb: 50, duration_days: 45 },
    { quota_gb: '50x', duration_days: 30 },
  ]) {
    const bad = await call('POST', '/api/v1/orders/intent', body, auth);
    assert.equal(bad.status, 400, JSON.stringify(body));
  }
  const recent = plans.recentOrderIntents();
  assert.equal(recent[0].quota_gb, 75);
  assert.equal(recent[0].duration_days, 90);
});

test('plans endpoint is fast enough for instant purchase opening', async () => {
  const started = Date.now();
  for (let i = 0; i < 20; i++) {
    const r = await call('GET', '/api/v1/plans');
    assert.equal(r.status, 200);
  }
  assert.ok(Date.now() - started < 2000, '20 plans calls should stay under 2s locally');
});
