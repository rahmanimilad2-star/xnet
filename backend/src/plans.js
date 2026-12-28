'use strict';

const settings = require('./settings');
const { getDb } = require('./db');

// Owner pricing: 15,000 Toman per GB. Unlimited is modelled for later but
// stays disabled/hidden until the owner sets its price.
const PLANS = Object.freeze([
  Object.freeze({ id: 'gb20-1m', title_fa: '۲۰ گیگ — ۱ ماهه', quota_gb: 20, duration_days: 30, unlimited: false, enabled: true }),
  Object.freeze({ id: 'gb40-1m', title_fa: '۴۰ گیگ — ۱ ماهه', quota_gb: 40, duration_days: 30, unlimited: false, enabled: true }),
  Object.freeze({ id: 'gb60-2m', title_fa: '۶۰ گیگ — ۲ ماهه', quota_gb: 60, duration_days: 60, unlimited: false, enabled: true }),
  Object.freeze({ id: 'unlimited', title_fa: 'نامحدود', quota_gb: null, duration_days: 30, unlimited: true, enabled: false }),
]);

function pricePerGb() {
  const n = Number(settings.get('price_per_gb_toman'));
  return Number.isFinite(n) && n > 0 ? n : 15000;
}

function planView(plan, perGb = pricePerGb()) {
  return {
    id: plan.id,
    title_fa: plan.title_fa,
    quota_gb: plan.quota_gb,
    duration_days: plan.duration_days,
    unlimited: plan.unlimited,
    price_toman: plan.unlimited ? null : plan.quota_gb * perGb,
  };
}

function visiblePlans() {
  const perGb = pricePerGb();
  return PLANS.filter((p) => p.enabled).map((p) => planView(p, perGb));
}

function findPlan(id) {
  return PLANS.find((p) => p.id === id && p.enabled) || null;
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
    configured: /^\d{16}$/.test(card) && holder.trim().length > 0,
    activation: 'manual_support',
    instructions_fa: 'مبلغ را کارت‌به‌کارت کنید و رسید را برای پشتیبانی بفرستید؛ فعال‌سازی پس از تأیید پشتیبانی انجام می‌شود.',
  };
}

const CUSTOM_PLAN = Object.freeze({ min_gb: 5, max_gb: 200, step_gb: 5, durations_days: Object.freeze([30, 60, 90]) });

function customPlanView(quotaGb, durationDays, perGb = pricePerGb()) {
  return {
    id: `custom-${quotaGb}gb-${durationDays}d`,
    title_fa: `${quotaGb} گیگ — ${durationDays} روزه`,
    quota_gb: quotaGb,
    duration_days: durationDays,
    unlimited: false,
    price_toman: quotaGb * perGb,
    custom: true,
  };
}

function validateCustomPlan(quotaGb, durationDays) {
  if (!Number.isInteger(quotaGb) || quotaGb < CUSTOM_PLAN.min_gb || quotaGb > CUSTOM_PLAN.max_gb || quotaGb % CUSTOM_PLAN.step_gb !== 0) return null;
  if (!CUSTOM_PLAN.durations_days.includes(durationDays)) return null;
  return customPlanView(quotaGb, durationDays);
}

function publicPlans() {
  return {
    currency: 'toman',
    price_per_gb_toman: pricePerGb(),
    plans: visiblePlans(),
    custom_plan: { ...CUSTOM_PLAN, durations_days: [...CUSTOM_PLAN.durations_days] },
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
    duration_days INTEGER
  )`);
  const cols = new Set(db.prepare('PRAGMA table_info(order_intents)').all().map((c) => c.name));
  if (!cols.has('quota_gb')) db.exec('ALTER TABLE order_intents ADD COLUMN quota_gb INTEGER');
  if (!cols.has('duration_days')) db.exec('ALTER TABLE order_intents ADD COLUMN duration_days INTEGER');
}

function createOrderIntent(userId, planId, custom = null) {
  let view;
  if (custom) {
    view = validateCustomPlan(custom.quota_gb, custom.duration_days);
    if (!view) return null;
  } else {
    const plan = findPlan(planId);
    if (!plan) return null;
    view = planView(plan);
  }
  ensureOrdersTable();
  const amount = view.price_toman;
  const now = Date.now();
  const info = getDb().prepare(
    'INSERT INTO order_intents(user_id,plan_id,amount_toman,status,created_at,quota_gb,duration_days) VALUES (?,?,?,?,?,?,?)'
  ).run(userId, view.id, amount, 'pending_receipt', now, view.quota_gb, view.duration_days);
  return { id: Number(info.lastInsertRowid), plan: view, amount_toman: amount, status: 'pending_receipt', created_at: now, payment: paymentView() };
}

function recentOrderIntents(limit = 50) {
  ensureOrdersTable();
  return getDb().prepare(`SELECT o.id,o.plan_id,o.amount_toman,o.status,o.created_at,o.quota_gb,o.duration_days,u.username
    FROM order_intents o JOIN users u ON u.id=o.user_id ORDER BY o.id DESC LIMIT ?`).all(limit);
}

module.exports = { PLANS, CUSTOM_PLAN, pricePerGb, planView, visiblePlans, findPlan, customPlanView, validateCustomPlan, paymentView, publicPlans, ensureOrdersTable, createOrderIntent, recentOrderIntents };
