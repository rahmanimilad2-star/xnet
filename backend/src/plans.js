'use strict';

const crypto = require('node:crypto');
const settings = require('./settings');
const { getDb } = require('./db');
const { HttpError } = require('./http');

// Order-intent abuse guard: at most this many distinct pending intents per
// user inside the window. Repeating the identical intent inside the window
// returns the existing pending order instead of creating a new row.
const ORDER_INTENT_PENDING_LIMIT = 3;
const ORDER_INTENT_WINDOW_MS = 24 * 60 * 60 * 1000;

const CUSTOM_PLAN = Object.freeze({ min_gb: 5, max_gb: 200, step_gb: 5 });
const DEFAULT_CUSTOM_DURATIONS = Object.freeze([
  Object.freeze({ duration_days: 30, multiplier_percent: 100, active: true, sort_order: 10 }),
  Object.freeze({ duration_days: 60, multiplier_percent: 200, active: true, sort_order: 20 }),
  Object.freeze({ duration_days: 90, multiplier_percent: 300, active: true, sort_order: 30 }),
]);

function pricePerGb() {
  const n = Number(settings.get('price_per_gb_toman'));
  return Number.isInteger(n) && n > 0 ? n : 15000;
}

function defaultPlans() {
  const perGb = pricePerGb();
  return [
    { id: 'gb20-1m', name: '۲۰ گیگ — ۱ ماهه', quota_gb: 20, duration_days: 30, price_toman: 20 * perGb, unlimited: false, active: true, sort_order: 10 },
    { id: 'gb40-1m', name: '۴۰ گیگ — ۱ ماهه', quota_gb: 40, duration_days: 30, price_toman: 40 * perGb, unlimited: false, active: true, sort_order: 20 },
    { id: 'gb60-2m', name: '۶۰ گیگ — ۲ ماهه', quota_gb: 60, duration_days: 60, price_toman: 60 * perGb, unlimited: false, active: true, sort_order: 30 },
    { id: 'unlimited', name: 'نامحدود', quota_gb: null, duration_days: 30, price_toman: 0, unlimited: true, active: false, sort_order: 40 },
  ];
}

// Backwards-compatible export for older code/tests. Live plans come from DB.
const PLANS = Object.freeze(defaultPlans().map((p) => Object.freeze({
  ...p, title_fa: p.name, enabled: p.active,
})));

function ensurePurchaseTables(db = getDb()) {
  settings.ensureTable(db);
  db.exec(`
    CREATE TABLE IF NOT EXISTS purchase_plans (
      id TEXT PRIMARY KEY,
      name TEXT NOT NULL,
      quota_gb INTEGER,
      duration_days INTEGER NOT NULL,
      price_toman INTEGER NOT NULL,
      unlimited INTEGER NOT NULL DEFAULT 0,
      active INTEGER NOT NULL DEFAULT 1,
      sort_order INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );
    CREATE INDEX IF NOT EXISTS idx_purchase_plans_active_order
      ON purchase_plans(active,sort_order,id);
    CREATE TABLE IF NOT EXISTS custom_duration_pricing (
      duration_days INTEGER PRIMARY KEY,
      multiplier_percent INTEGER NOT NULL,
      active INTEGER NOT NULL DEFAULT 1,
      sort_order INTEGER NOT NULL DEFAULT 0,
      updated_at INTEGER NOT NULL
    );
  `);

  const marker = db.prepare("SELECT value FROM settings WHERE key='purchase_plans_initialized'").get();
  if (marker?.value === 'true') return;

  const now = Date.now();
  db.exec('BEGIN IMMEDIATE');
  try {
    const again = db.prepare("SELECT value FROM settings WHERE key='purchase_plans_initialized'").get();
    if (again?.value !== 'true') {
      const insertPlan = db.prepare(`INSERT OR IGNORE INTO purchase_plans
        (id,name,quota_gb,duration_days,price_toman,unlimited,active,sort_order,created_at,updated_at)
        VALUES (?,?,?,?,?,?,?,?,?,?)`);
      for (const p of defaultPlans()) {
        insertPlan.run(p.id, p.name, p.quota_gb, p.duration_days, p.price_toman,
          p.unlimited ? 1 : 0, p.active ? 1 : 0, p.sort_order, now, now);
      }
      const insertDuration = db.prepare(`INSERT OR IGNORE INTO custom_duration_pricing
        (duration_days,multiplier_percent,active,sort_order,updated_at) VALUES (?,?,?,?,?)`);
      for (const d of DEFAULT_CUSTOM_DURATIONS) {
        insertDuration.run(d.duration_days, d.multiplier_percent, d.active ? 1 : 0, d.sort_order, now);
      }
      db.prepare(`INSERT INTO settings(key,value,updated_at) VALUES ('purchase_plans_initialized','true',?)
        ON CONFLICT(key) DO UPDATE SET value='true',updated_at=excluded.updated_at`).run(now);
    }
    db.exec('COMMIT');
  } catch (e) {
    try { db.exec('ROLLBACK'); } catch { /* already closed */ }
    throw e;
  }
}

function durationMonths(days) {
  return days % 30 === 0 ? days / 30 : null;
}

function planView(plan) {
  const active = Boolean(plan.active ?? plan.enabled);
  return {
    id: String(plan.id),
    name: String(plan.name ?? plan.title_fa ?? ''),
    title_fa: String(plan.name ?? plan.title_fa ?? ''),
    quota_gb: plan.quota_gb == null ? null : Number(plan.quota_gb),
    duration_days: Number(plan.duration_days),
    duration_months: durationMonths(Number(plan.duration_days)),
    unlimited: Boolean(plan.unlimited),
    active,
    enabled: active,
    sort_order: Number(plan.sort_order || 0),
    price_toman: Number(plan.price_toman),
  };
}

function allPlans() {
  ensurePurchaseTables();
  return getDb().prepare('SELECT * FROM purchase_plans ORDER BY sort_order,id').all().map(planView);
}

function visiblePlans() {
  return allPlans().filter((p) => p.active && p.price_toman > 0);
}

function findPlan(id, { activeOnly = true } = {}) {
  ensurePurchaseTables();
  const row = getDb().prepare('SELECT * FROM purchase_plans WHERE id=?').get(String(id || ''));
  if (!row) return null;
  const view = planView(row);
  if (activeOnly && (!view.active || view.price_toman <= 0)) return null;
  return view;
}

function validationError(message) {
  return new HttpError(400, 'VALIDATION', message);
}

function integer(value, label, min, max) {
  if (typeof value === 'boolean' || value === '' || value == null) throw validationError(`${label} نامعتبر است`);
  const n = Number(value);
  if (!Number.isInteger(n) || n < min || n > max) throw validationError(`${label} نامعتبر است`);
  return n;
}

function booleanValue(value, fallback = false) {
  if (value === undefined) return fallback;
  if (typeof value !== 'boolean') throw validationError('مقدار فعال/غیرفعال نامعتبر است');
  return value;
}

function normalizePlan(input, existingId = null) {
  if (!input || typeof input !== 'object' || Array.isArray(input)) throw validationError('پلن نامعتبر است');
  let id = existingId || (input.id ? String(input.id).trim() : '');
  if (!id) id = `plan-${Date.now().toString(36)}-${crypto.randomBytes(4).toString('hex')}`;
  if (!/^[A-Za-z0-9_-]{1,64}$/.test(id)) throw validationError('شناسه پلن نامعتبر است');

  const name = String(input.name ?? input.title_fa ?? '').trim().replace(/\s+/g, ' ');
  if (!name || name.length > 80 || /[\u0000-\u001f\u007f]/.test(name)) {
    throw validationError('نام پلن باید بین ۱ تا ۸۰ کاراکتر باشد');
  }

  const unlimited = booleanValue(input.unlimited, false);
  const quotaGb = unlimited ? null : integer(input.quota_gb, 'حجم پلن', 1, 100000);

  let durationDays;
  if (input.duration_days !== undefined && input.duration_days !== null && input.duration_days !== '') {
    durationDays = integer(input.duration_days, 'مدت پلن', 1, 3650);
    if (input.duration_months !== undefined && input.duration_months !== null && input.duration_months !== '' &&
        Math.round(Number(input.duration_months) * 30) !== durationDays) {
      throw validationError('مدت روز و ماه پلن با هم هماهنگ نیستند');
    }
  } else if (input.duration_months !== undefined && input.duration_months !== null && input.duration_months !== '') {
    const months = Number(input.duration_months);
    if (!Number.isFinite(months) || months <= 0 || months > 120) throw validationError('مدت ماهانه پلن نامعتبر است');
    durationDays = Math.round(months * 30);
    if (durationDays < 1 || durationDays > 3650) throw validationError('مدت ماهانه پلن نامعتبر است');
  } else {
    throw validationError('مدت پلن را وارد کنید');
  }

  const price = integer(input.price_toman, 'قیمت پلن', 0, 1000000000000);
  const active = booleanValue(input.active ?? input.enabled, true);
  if (active && price <= 0) throw validationError('پلن فعال باید قیمت داشته باشد');
  const sortOrder = input.sort_order === undefined ? 0 : integer(input.sort_order, 'ترتیب پلن', -10000, 10000);

  return {
    id, name, quota_gb: quotaGb, duration_days: durationDays,
    price_toman: price, unlimited, active, sort_order: sortOrder,
  };
}

function writePlan(db, plan, now) {
  db.prepare(`INSERT INTO purchase_plans
    (id,name,quota_gb,duration_days,price_toman,unlimited,active,sort_order,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,?,?)
    ON CONFLICT(id) DO UPDATE SET
      name=excluded.name,quota_gb=excluded.quota_gb,duration_days=excluded.duration_days,
      price_toman=excluded.price_toman,unlimited=excluded.unlimited,active=excluded.active,
      sort_order=excluded.sort_order,updated_at=excluded.updated_at`)
    .run(plan.id, plan.name, plan.quota_gb, plan.duration_days, plan.price_toman,
      plan.unlimited ? 1 : 0, plan.active ? 1 : 0, plan.sort_order, now, now);
}

function createPlan(input) {
  ensurePurchaseTables();
  const plan = normalizePlan(input);
  if (findPlan(plan.id, { activeOnly: false })) throw validationError('شناسه پلن تکراری است');
  writePlan(getDb(), plan, Date.now());
  return findPlan(plan.id, { activeOnly: false });
}

function updatePlan(id, input) {
  ensurePurchaseTables();
  if (!findPlan(id, { activeOnly: false })) return null;
  const plan = normalizePlan({ ...input, id }, String(id));
  writePlan(getDb(), plan, Date.now());
  return findPlan(plan.id, { activeOnly: false });
}

function deletePlan(id) {
  ensurePurchaseTables();
  return getDb().prepare('DELETE FROM purchase_plans WHERE id=?').run(String(id || '')).changes > 0;
}

function normalizeCustomDurations(input) {
  if (!Array.isArray(input) || input.length < 1 || input.length > 24) {
    throw validationError('حداقل یک مدت برای حجم دلخواه لازم است');
  }
  const seen = new Set();
  return input.map((row, index) => {
    if (!row || typeof row !== 'object' || Array.isArray(row)) throw validationError('قیمت مدت نامعتبر است');
    let days;
    if (row.duration_days !== undefined && row.duration_days !== null && row.duration_days !== '') {
      days = integer(row.duration_days, 'مدت حجم دلخواه', 1, 3650);
    } else {
      const months = Number(row.duration_months);
      if (!Number.isFinite(months) || months <= 0 || months > 120) throw validationError('مدت ماهانه حجم دلخواه نامعتبر است');
      days = Math.round(months * 30);
    }
    if (seen.has(days)) throw validationError('مدت‌های حجم دلخواه تکراری‌اند');
    seen.add(days);
    return {
      duration_days: days,
      duration_months: durationMonths(days),
      multiplier_percent: integer(row.multiplier_percent, 'ضریب قیمت مدت', 1, 10000),
      active: booleanValue(row.active, true),
      sort_order: row.sort_order === undefined ? (index + 1) * 10 : integer(row.sort_order, 'ترتیب مدت', -10000, 10000),
    };
  }).sort((a, b) => a.sort_order - b.sort_order || a.duration_days - b.duration_days);
}

function allCustomDurations() {
  ensurePurchaseTables();
  return getDb().prepare('SELECT * FROM custom_duration_pricing ORDER BY sort_order,duration_days').all().map((row) => ({
    duration_days: Number(row.duration_days),
    duration_months: durationMonths(Number(row.duration_days)),
    multiplier_percent: Number(row.multiplier_percent),
    active: Boolean(row.active),
    sort_order: Number(row.sort_order || 0),
  }));
}

function activeCustomDurations() {
  return allCustomDurations().filter((d) => d.active);
}

function replaceCustomDurations(input, db = getDb()) {
  const rows = normalizeCustomDurations(input);
  if (!rows.some((r) => r.active)) throw validationError('حداقل یک مدت فعال برای حجم دلخواه لازم است');
  const now = Date.now();
  db.prepare('DELETE FROM custom_duration_pricing').run();
  const insert = db.prepare(`INSERT INTO custom_duration_pricing
    (duration_days,multiplier_percent,active,sort_order,updated_at) VALUES (?,?,?,?,?)`);
  for (const row of rows) insert.run(row.duration_days, row.multiplier_percent, row.active ? 1 : 0, row.sort_order, now);
  return rows;
}

function replacePurchaseConfig(input) {
  ensurePurchaseTables();
  if (!input || !Array.isArray(input.plans) || input.plans.length > 50) {
    throw validationError('فهرست پلن‌ها نامعتبر است');
  }
  const plans = input.plans.map((p) => normalizePlan(p));
  const ids = new Set();
  for (const plan of plans) {
    if (ids.has(plan.id)) throw validationError('شناسه پلن تکراری است');
    ids.add(plan.id);
  }
  const durations = normalizeCustomDurations(input.custom_durations);
  if (!durations.some((d) => d.active)) throw validationError('حداقل یک مدت فعال برای حجم دلخواه لازم است');

  const db = getDb();
  const now = Date.now();
  db.exec('BEGIN IMMEDIATE');
  try {
    db.prepare('DELETE FROM purchase_plans').run();
    for (const plan of plans) writePlan(db, plan, now);
    replaceCustomDurations(durations, db);
    db.exec('COMMIT');
  } catch (e) {
    try { db.exec('ROLLBACK'); } catch { /* already closed */ }
    throw e;
  }
  return adminPurchaseConfig();
}

function adminPurchaseConfig() {
  return {
    plans: allPlans(),
    custom_durations: allCustomDurations(),
    custom_plan: {
      ...CUSTOM_PLAN,
      durations: allCustomDurations(),
      durations_days: activeCustomDurations().map((d) => d.duration_days),
    },
    price_per_gb_toman: pricePerGb(),
  };
}

function paymentView() {
  const card = String(settings.get('payment_card_number') || '');
  const holder = String(settings.get('payment_card_holder') || '');
  const support = String(settings.get('support_telegram') || '@rahmani208');
  return {
    method: 'card_to_card',
    card_number: card,
    card_holder: holder,
    support_telegram: support.startsWith('@') ? support : `@${support}`,
    configured: settings.isValidCardNumber(card) && holder.trim().length > 0,
    activation: 'manual_support',
    instructions_fa: 'مبلغ را کارت‌به‌کارت کنید و رسید را برای پشتیبانی بفرستید؛ فعال‌سازی پس از تأیید پشتیبانی انجام می‌شود.',
  };
}

function customDurationPricing(durationDays) {
  return activeCustomDurations().find((d) => d.duration_days === durationDays) || null;
}

function customPlanView(quotaGb, durationDays, perGb = pricePerGb()) {
  const pricing = customDurationPricing(durationDays);
  if (!pricing) return null;
  const price = Math.round(quotaGb * perGb * pricing.multiplier_percent / 100);
  const name = `${quotaGb} گیگ — ${durationDays} روزه`;
  return {
    id: `custom-${quotaGb}gb-${durationDays}d`,
    name,
    title_fa: name,
    quota_gb: quotaGb,
    duration_days: durationDays,
    duration_months: durationMonths(durationDays),
    unlimited: false,
    active: true,
    enabled: true,
    sort_order: pricing.sort_order,
    multiplier_percent: pricing.multiplier_percent,
    price_toman: price,
    custom: true,
  };
}

function validateCustomPlan(quotaGb, durationDays) {
  if (!Number.isInteger(quotaGb) || quotaGb < CUSTOM_PLAN.min_gb || quotaGb > CUSTOM_PLAN.max_gb || quotaGb % CUSTOM_PLAN.step_gb !== 0) return null;
  if (!Number.isInteger(durationDays)) return null;
  return customPlanView(quotaGb, durationDays);
}

function publicPlans() {
  const durations = activeCustomDurations();
  return {
    currency: 'toman',
    price_per_gb_toman: pricePerGb(),
    plans: visiblePlans(),
    custom_plan: {
      ...CUSTOM_PLAN,
      durations,
      durations_days: durations.map((d) => d.duration_days),
      pricing_formula_fa: 'حجم × قیمت هر گیگ × ضریب مدت',
    },
    payment: paymentView(),
  };
}

function ensureOrdersTable(db = getDb()) {
  db.exec(`CREATE TABLE IF NOT EXISTS order_intents (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    plan_id TEXT NOT NULL,
    amount_toman INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'pending_receipt',
    created_at INTEGER NOT NULL,
    quota_gb INTEGER,
    duration_days INTEGER,
    plan_name TEXT,
    plan_snapshot TEXT
  )`);
  const cols = new Set(db.prepare('PRAGMA table_info(order_intents)').all().map((c) => c.name));
  if (!cols.has('quota_gb')) db.exec('ALTER TABLE order_intents ADD COLUMN quota_gb INTEGER');
  if (!cols.has('duration_days')) db.exec('ALTER TABLE order_intents ADD COLUMN duration_days INTEGER');
  if (!cols.has('plan_name')) db.exec('ALTER TABLE order_intents ADD COLUMN plan_name TEXT');
  if (!cols.has('plan_snapshot')) db.exec('ALTER TABLE order_intents ADD COLUMN plan_snapshot TEXT');
  db.exec('CREATE INDEX IF NOT EXISTS idx_order_intents_user_pending ON order_intents(user_id,status,created_at)');
}

function createOrderIntent(userId, planId, custom = null) {
  ensurePurchaseTables();
  let view;
  if (custom) {
    view = validateCustomPlan(custom.quota_gb, custom.duration_days);
    if (!view) return null;
  } else {
    view = findPlan(planId);
    if (!view) return null;
  }
  const db = getDb();
  const user = db.prepare('SELECT status FROM users WHERE id=?').get(userId);
  if (user && user.status === 'blocked') {
    throw new HttpError(403, 'BLOCKED', 'حساب شما مسدود شده است. با پشتیبانی تماس بگیرید.');
  }
  const payment = paymentView();
  if (!payment.configured) {
    throw new HttpError(503, 'PAYMENT_NOT_CONFIGURED', 'پرداخت در حال حاضر فعال نیست؛ کمی بعد دوباره تلاش کنید یا با پشتیبانی تماس بگیرید');
  }
  ensureOrdersTable();
  const amount = view.price_toman;
  const snapshot = JSON.stringify(view);
  const now = Date.now();
  const since = now - ORDER_INTENT_WINDOW_MS;
  db.exec('BEGIN IMMEDIATE');
  try {
    const existing = db.prepare(
      `SELECT id,created_at,plan_snapshot FROM order_intents
       WHERE user_id=? AND status='pending_receipt' AND created_at>=?
         AND plan_id=? AND amount_toman=? AND quota_gb IS ? AND duration_days IS ?
       ORDER BY id DESC LIMIT 1`
    ).get(userId, since, view.id, amount, view.quota_gb, view.duration_days);
    if (existing) {
      let existingPlan = view;
      try { if (existing.plan_snapshot) existingPlan = JSON.parse(existing.plan_snapshot); } catch { /* keep current view */ }
      db.exec('COMMIT');
      return { id: Number(existing.id), plan: existingPlan, amount_toman: amount, status: 'pending_receipt', created_at: existing.created_at, payment, reused: true };
    }
    const pending = db.prepare(
      `SELECT COUNT(*) AS n, MIN(created_at) AS oldest FROM order_intents
       WHERE user_id=? AND status='pending_receipt' AND created_at>=?`
    ).get(userId, since);
    if (pending.n >= ORDER_INTENT_PENDING_LIMIT) {
      const retryAfter = Math.max(1, Math.ceil((pending.oldest + ORDER_INTENT_WINDOW_MS - now) / 1000));
      throw new HttpError(429, 'TOO_MANY_PENDING_ORDERS', 'سفارش در انتظار پرداخت زیاد دارید؛ ابتدا یکی از آن‌ها را تکمیل کنید یا بعداً تلاش کنید', { retry_after: retryAfter });
    }
    const info = db.prepare(
      `INSERT INTO order_intents
       (user_id,plan_id,plan_name,plan_snapshot,amount_toman,status,created_at,quota_gb,duration_days)
       VALUES (?,?,?,?,?,?,?,?,?)`
    ).run(userId, view.id, view.name, snapshot, amount, 'pending_receipt', now, view.quota_gb, view.duration_days);
    db.exec('COMMIT');
    return { id: Number(info.lastInsertRowid), plan: view, amount_toman: amount, status: 'pending_receipt', created_at: now, payment, reused: false };
  } catch (e) {
    try { db.exec('ROLLBACK'); } catch { /* already committed/rolled back */ }
    throw e;
  }
}

function recentOrderIntents(limit = 50) {
  ensureOrdersTable();
  return getDb().prepare(`SELECT o.id,o.plan_id,o.plan_name,o.plan_snapshot,o.amount_toman,o.status,
      o.created_at,o.quota_gb,o.duration_days,u.username
    FROM order_intents o JOIN users u ON u.id=o.user_id ORDER BY o.id DESC LIMIT ?`).all(limit)
    .map((row) => {
      let snapshot = null;
      try { snapshot = row.plan_snapshot ? JSON.parse(row.plan_snapshot) : null; } catch { snapshot = null; }
      return { ...row, plan_snapshot: snapshot };
    });
}

module.exports = {
  PLANS, CUSTOM_PLAN, DEFAULT_CUSTOM_DURATIONS,
  ORDER_INTENT_PENDING_LIMIT, ORDER_INTENT_WINDOW_MS,
  pricePerGb, planView, allPlans, visiblePlans, findPlan,
  createPlan, updatePlan, deletePlan,
  allCustomDurations, activeCustomDurations, replaceCustomDurations,
  replacePurchaseConfig, adminPurchaseConfig, ensurePurchaseTables,
  customPlanView, validateCustomPlan, paymentView, publicPlans,
  ensureOrdersTable, createOrderIntent, recentOrderIntents,
};
