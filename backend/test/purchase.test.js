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
const { Router, parseCookies } = require('../src/http');

function insertUser(username) {
  const now = Date.now();
  const info = getDb().prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES (?,?, 'active',0,?,'paid',?,?)`).run(username, hashPassword('BuyerPass123!'), now + 86400000, now, now);
  return Number(info.lastInsertRowid);
}
async function loginUser(username) {
  const login = await call('POST', '/api/v1/auth/login', { username, password: 'BuyerPass123!' });
  assert.equal(login.status, 200, JSON.stringify(login.body));
  return { Authorization: `Bearer ${login.body.token}` };
}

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
  assert.deepEqual(r.body.custom_plan.durations_days, [30, 60, 90]);
  assert.deepEqual(r.body.custom_plan.durations.map((d) => [d.duration_days, d.multiplier_percent]), [[30, 100], [60, 200], [90, 300]]);
  assert.deepEqual(r.body.plans.map((p) => [p.name, p.duration_months, p.active, p.sort_order]),
    [['۲۰ گیگ — ۱ ماهه', 1, true, 10], ['۴۰ گیگ — ۱ ماهه', 1, true, 20], ['۶۰ گیگ — ۲ ماهه', 2, true, 30]]);
  // Payment card/price must never be served from a stale cache.
  assert.equal(r.headers.get('cache-control'), 'no-store');
  const version = await call('GET', '/api/v1/app-version');
  assert.deepEqual([version.body.latest_version, version.body.latest_version_code], ['4.3.2', 98]);
  assert.equal(version.body.channel_url, 'https://t.me/xnet3');
  assert.deepEqual(Object.keys(version.body.universal).sort(), ['sha256', 'size_bytes', 'url']);
  assert.deepEqual(Object.keys(version.body.lite).sort(), ['sha256', 'size_bytes', 'url']);
});

test('order intent rejected 503 while payment is unconfigured', async () => {
  insertUser('earlybuyer');
  const auth = await loginUser('earlybuyer');
  const r = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(r.status, 503);
  assert.equal(r.body.error.code, 'PAYMENT_NOT_CONFIGURED');
  assert.equal(plans.recentOrderIntents().length, 0);
});

test('admin sets card/support; plans API exposes them; invalid card rejected', async () => {
  const bad = await call('PUT', '/api/admin/settings', { payment_card_number: '1234' }, { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(bad.status, 400);
  // 16 digits but failing the Luhn check digit.
  const badLuhn = await call('PUT', '/api/admin/settings', { payment_card_number: '6037-0000-0000-0000' }, { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(badLuhn.status, 400);
  assert.equal(settings.isValidCardNumber('6037991234567893'), true);
  assert.equal(settings.isValidCardNumber('6037000000000000'), false);
  const ok = await call('PUT', '/api/admin/settings',
    { payment_card_number: '6037-9912-3456-7893', payment_card_holder: 'تست', support_telegram: 'rahmani208' },
    { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(ok.status, 200);
  const r = await call('GET', '/api/v1/plans');
  assert.equal(r.body.payment.card_number, '6037991234567893');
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
  assert.equal(ok.body.order.amount_toman, 75 * 15000 * 3);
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

test('blocked user cannot create order intent (403)', async () => {
  const id = insertUser('blockedbuyer');
  const auth = await loginUser('blockedbuyer');
  getDb().prepare("UPDATE users SET status='blocked' WHERE id=?").run(id);
  const r = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(r.status, 403);
  assert.equal(r.body.error.code, 'BLOCKED');
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM order_intents WHERE user_id=?').get(id).n, 0);
});

test('order intent: identical repeat reuses pending order; distinct pending capped per user', async () => {
  const id = insertUser('capbuyer');
  const auth = await loginUser('capbuyer');
  const first = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(first.status, 200);
  assert.equal(first.body.order.reused, false);
  const repeat = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(repeat.status, 200);
  assert.equal(repeat.body.order.id, first.body.order.id);
  assert.equal(repeat.body.order.reused, true);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM order_intents WHERE user_id=?').get(id).n, 1);

  assert.equal((await call('POST', '/api/v1/orders/intent', { plan_id: 'gb40-1m' }, auth)).status, 200);
  assert.equal((await call('POST', '/api/v1/orders/intent', { quota_gb: 5, duration_days: 30 }, auth)).status, 200);
  const overCap = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb60-2m' }, auth);
  assert.equal(overCap.status, 429);
  assert.equal(overCap.body.error.code, 'TOO_MANY_PENDING_ORDERS');
  assert.ok(overCap.body.error.retry_after > 0);
  // Repeating an existing pending intent still works at the cap.
  const repeatAtCap = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(repeatAtCap.status, 200);
  assert.equal(repeatAtCap.body.order.id, first.body.order.id);
  assert.equal(getDb().prepare('SELECT COUNT(*) n FROM order_intents WHERE user_id=?').get(id).n, plans.ORDER_INTENT_PENDING_LIMIT);
});

test('pending intents older than the window do not count toward the cap', async () => {
  const id = insertUser('oldbuyer');
  const auth = await loginUser('oldbuyer');
  const old = Date.now() - plans.ORDER_INTENT_WINDOW_MS - 1000;
  const ins = getDb().prepare(
    "INSERT INTO order_intents(user_id,plan_id,amount_toman,status,created_at,quota_gb,duration_days) VALUES (?,?,?,'pending_receipt',?,?,?)"
  );
  for (const [planId, gb] of [['gb20-1m', 20], ['gb40-1m', 40], ['gb60-2m', 60]]) {
    ins.run(id, planId, gb * 15000, old, gb, 30);
  }
  const r = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(r.status, 200);
  assert.equal(r.body.order.reused, false);
});

test('price per GB must be a whole number of Toman', async () => {
  const bad = await call('PUT', '/api/admin/settings', { price_per_gb_toman: 15000.5 }, { Cookie: cookie, 'X-Requested-With': 'panel' });
  assert.equal(bad.status, 400);
  assert.throws(() => settings.update({ price_per_gb_toman: 0.5 }));
  assert.throws(() => settings.update({ price_per_gb_toman: true }));
  assert.equal(settings.get('price_per_gb_toman'), 15000);
  // A legacy fractional value already in the DB must not leak into amounts.
  getDb().prepare("UPDATE settings SET value='15000.5' WHERE key='price_per_gb_toman'").run();
  try {
    assert.equal(plans.pricePerGb(), 15000);
    assert.equal(plans.publicPlans().plans[0].price_toman, 300000);
  } finally {
    settings.update({ price_per_gb_toman: 15000 });
  }
});

test('malformed cookie is 401 and malformed path param is 400, not 500', async () => {
  const badCookie = await call('GET', '/api/admin/me', undefined, { Cookie: 'admin_session=%E0%A4%A' });
  assert.equal(badCookie.status, 401);
  const badPath = await call('GET', '/api/admin/users/%E0%A4%A', undefined, { Cookie: cookie });
  assert.equal(badPath.status, 400);
  assert.equal(badPath.body.error.code, 'BAD_PATH');
  assert.deepEqual(parseCookies({ headers: { cookie: 'admin_session=%' } }), { admin_session: '%' });
  const router = new Router();
  router.get('/x/:id', () => ({}));
  assert.throws(() => router.match('GET', '/x/%E0%A4%A'), (e) => e.status === 400 && e.code === 'BAD_PATH');
});


test('admin can add/edit/delete plans and edit custom duration pricing', async () => {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  const cardBefore = settings.get('payment_card_number');
  const created = await call('POST', '/api/admin/purchase-plans', {
    name: 'ویژه سه‌ماهه', quota_gb: 100, duration_months: 3,
    price_toman: 1200000, active: true, sort_order: 5,
  }, headers);
  assert.equal(created.status, 200, JSON.stringify(created.body));
  assert.equal(created.body.plan.duration_days, 90);
  assert.equal(created.body.plan.duration_months, 3);
  const id = created.body.plan.id;

  let pub = await call('GET', '/api/v1/plans');
  assert.equal(pub.body.plans[0].id, id);
  assert.equal(pub.body.plans[0].name, 'ویژه سه‌ماهه');
  assert.equal(pub.body.payment.card_number, cardBefore);

  const edited = await call('PUT', `/api/admin/purchase-plans/${id}`, {
    name: 'ویژه ویرایش‌شده', quota_gb: 120, duration_days: 45,
    price_toman: 999000, active: false, sort_order: 1,
  }, headers);
  assert.equal(edited.status, 200, JSON.stringify(edited.body));
  pub = await call('GET', '/api/v1/plans');
  assert.equal(pub.body.plans.some((p) => p.id === id), false);

  const invalid = await call('POST', '/api/admin/purchase-plans', {
    name: 'بد', quota_gb: 0, duration_days: 30, price_toman: 1000, active: true,
  }, headers);
  assert.equal(invalid.status, 400);

  const durations = await call('PUT', '/api/admin/custom-duration-pricing', {
    durations: [
      { duration_days: 30, multiplier_percent: 100, active: true, sort_order: 10 },
      { duration_days: 60, multiplier_percent: 175, active: true, sort_order: 20 },
      { duration_days: 90, multiplier_percent: 240, active: true, sort_order: 30 },
    ],
  }, headers);
  assert.equal(durations.status, 200, JSON.stringify(durations.body));
  assert.equal(plans.validateCustomPlan(40, 60).price_toman, 40 * 15000 * 1.75);
  assert.equal(plans.validateCustomPlan(40, 90).price_toman, 40 * 15000 * 2.4);

  const deleted = await call('DELETE', `/api/admin/purchase-plans/${id}`, undefined, headers);
  assert.equal(deleted.status, 200);
  assert.equal(plans.findPlan(id, { activeOnly: false }), null);
});

test('bulk plan save preserves IDs/order and order keeps snapshot after later edits', async () => {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  const before = plans.adminPurchaseConfig();
  const changed = before.plans.map((p) => p.id === 'gb20-1m'
    ? { ...p, name: 'شروع اقتصادی', quota_gb: 25, duration_days: undefined, duration_months: 2, price_toman: 432100, sort_order: 1 }
    : p);
  const saved = await call('PUT', '/api/admin/purchase-plans', {
    plans: changed,
    custom_durations: before.custom_durations,
  }, headers);
  assert.equal(saved.status, 200, JSON.stringify(saved.body));
  assert.equal(saved.body.plans[0].id, 'gb20-1m');
  assert.equal(saved.body.plans[0].name, 'شروع اقتصادی');
  assert.equal(saved.body.plans[0].duration_days, 60);

  insertUser('snapshotbuyer');
  const auth = await loginUser('snapshotbuyer');
  const order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(order.status, 200, JSON.stringify(order.body));
  assert.equal(order.body.order.amount_toman, 432100);
  assert.equal(order.body.order.plan.name, 'شروع اقتصادی');
  assert.equal(order.body.order.plan.quota_gb, 25);
  assert.equal(order.body.order.plan.duration_days, 60);

  const after = plans.adminPurchaseConfig();
  await call('PUT', '/api/admin/purchase-plans', {
    plans: after.plans.map((p) => p.id === 'gb20-1m'
      ? { ...p, name: 'نام بعدی', quota_gb: 20, duration_days: 30, price_toman: 300000, sort_order: 10 }
      : p),
    custom_durations: [
      { duration_days: 30, multiplier_percent: 100, active: true, sort_order: 10 },
      { duration_days: 60, multiplier_percent: 200, active: true, sort_order: 20 },
      { duration_days: 90, multiplier_percent: 300, active: true, sort_order: 30 },
    ],
  }, headers);
  const recent = plans.recentOrderIntents().find((o) => o.id === order.body.order.id);
  assert.equal(recent.plan_name, 'شروع اقتصادی');
  assert.equal(recent.plan_snapshot.name, 'شروع اقتصادی');
  assert.equal(recent.plan_snapshot.quota_gb, 25);
  assert.equal(recent.amount_toman, 432100);
});

test('order code is returned, reused, and searchable in panel orders', async () => {
  insertUser('codebuyer');
  const auth = await loginUser('codebuyer');
  const first = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(first.status, 200, JSON.stringify(first.body));
  assert.match(first.body.order.code, /^XNET-[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{8}$/);
  assert.equal(first.body.order.username, 'codebuyer');
  const repeat = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(repeat.body.order.code, first.body.order.code);

  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  const compact = first.body.order.code.replace('-', '').toLowerCase();
  const byCode = await call('GET', `/api/admin/orders?q=${compact}&status=pending_receipt`, undefined, headers);
  assert.equal(byCode.status, 200);
  assert.deepEqual(byCode.body.orders.map((o) => o.id), [first.body.order.id]);
  const byUser = await call('GET', '/api/admin/orders?q=codebuyer', undefined, headers);
  assert.equal(byUser.body.orders[0].code, first.body.order.code);
  const anon = await call('GET', '/api/admin/orders');
  assert.equal(anon.status, 401);
});

test('approving a free user order converts to paid once and is idempotent', async () => {
  const now = Date.now();
  const info = getDb().prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,account_type,created_at,updated_at)
    VALUES (?,?, 'active',0,?,'free',?,?)`).run('freebuyer', hashPassword('BuyerPass123!'), now + 86400000, now, now);
  const userId = Number(info.lastInsertRowid);
  const auth = await loginUser('freebuyer');
  const order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  assert.equal(order.status, 200, JSON.stringify(order.body));
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  const approved = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(approved.status, 200, JSON.stringify(approved.body));
  assert.equal(approved.body.changed, true);
  assert.equal(approved.body.order.status, 'approved');
  const user = getDb().prepare('SELECT * FROM users WHERE id=?').get(userId);
  assert.equal(user.account_type, 'paid');
  assert.equal(user.quota_bytes, order.body.order.plan.quota_gb * 1024 ** 3);
  assert.ok(user.expires_at >= now + order.body.order.plan.duration_days * 86400000);
  assert.ok(user.expires_at <= now + (order.body.order.plan.duration_days + 2) * 86400000);

  const again = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(again.status, 200);
  assert.equal(again.body.already, true);
  assert.equal(again.body.changed, false);
  const afterAgain = getDb().prepare('SELECT * FROM users WHERE id=?').get(userId);
  assert.equal(afterAgain.quota_bytes, user.quota_bytes);
  assert.equal(afterAgain.expires_at, user.expires_at);
  const reject = await call('POST', `/api/admin/orders/${order.body.order.id}/reject`, {}, headers);
  assert.equal(reject.status, 409);
  assert.equal(reject.body.error.code, 'ORDER_ALREADY_REVIEWED');
});

test('approval extends active paid entitlement and clean-starts quota-exceeded entitlement', async () => {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  const activeId = insertUser('activebuyer');
  const activeExpiry = Date.now() + 10 * 86400000;
  getDb().prepare('UPDATE users SET quota_bytes=?,expires_at=? WHERE id=?').run(5 * 1024 ** 3, activeExpiry, activeId);
  let auth = await loginUser('activebuyer');
  let order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  let approved = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(approved.status, 200, JSON.stringify(approved.body));
  let user = getDb().prepare('SELECT * FROM users WHERE id=?').get(activeId);
  assert.equal(user.quota_bytes, (5 + order.body.order.plan.quota_gb) * 1024 ** 3);
  assert.equal(user.expires_at, activeExpiry + order.body.order.plan.duration_days * 86400000);

  const exhaustedId = insertUser('exhaustedbuyer');
  getDb().prepare('UPDATE users SET quota_bytes=?,expires_at=? WHERE id=?')
    .run(20 * 1024 ** 3, Date.now() + 10 * 86400000, exhaustedId);
  const server = getDb().prepare(`INSERT INTO servers(name,created_at,updated_at) VALUES ('test',?,?)`)
    .run(Date.now(), Date.now());
  getDb().prepare(`INSERT INTO user_clients(user_id,server_id,inbound_id,protocol,email,client_key,up_bytes,down_bytes,created_at)
    VALUES (?,?,1,'vless','exhausted','key',?,?,?)`)
    .run(exhaustedId, Number(server.lastInsertRowid), 21 * 1024 ** 3, 0, Date.now());
  auth = await loginUser('exhaustedbuyer');
  order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  approved = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(approved.status, 200, JSON.stringify(approved.body));
  assert.equal(approved.body.activation.clean_start, true);
  assert.equal(approved.body.activation.usage_reset, true);
  user = getDb().prepare('SELECT * FROM users WHERE id=?').get(exhaustedId);
  assert.equal(user.quota_bytes, order.body.order.plan.quota_gb * 1024 ** 3);
  const usage = getDb().prepare('SELECT up_bytes-base_up AS used FROM user_clients WHERE user_id=?').get(exhaustedId);
  assert.equal(usage.used, 0);
});

test('reject is idempotent, cannot later approve, and blocked approval stays pending', async () => {
  const headers = { Cookie: cookie, 'X-Requested-With': 'panel' };
  insertUser('rejectbuyer');
  let auth = await loginUser('rejectbuyer');
  let order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  const rejected = await call('POST', `/api/admin/orders/${order.body.order.id}/reject`, { note: 'رسید نامعتبر' }, headers);
  assert.equal(rejected.status, 200, JSON.stringify(rejected.body));
  assert.equal(rejected.body.order.status, 'rejected');
  assert.equal(rejected.body.order.review_note, 'رسید نامعتبر');
  const again = await call('POST', `/api/admin/orders/${order.body.order.id}/reject`, {}, headers);
  assert.equal(again.body.already, true);
  const approveRejected = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(approveRejected.status, 409);

  const blockedId = insertUser('laterblocked');
  auth = await loginUser('laterblocked');
  order = await call('POST', '/api/v1/orders/intent', { plan_id: 'gb20-1m' }, auth);
  getDb().prepare("UPDATE users SET status='blocked' WHERE id=?").run(blockedId);
  const blocked = await call('POST', `/api/admin/orders/${order.body.order.id}/approve`, {}, headers);
  assert.equal(blocked.status, 409);
  assert.equal(blocked.body.error.code, 'USER_BLOCKED');
  assert.equal(plans.getOrderById(order.body.order.id).status, 'pending_receipt');
});
