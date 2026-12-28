'use strict';
// Transition-only Telegram health alerts. State is persisted so restarts do
// not re-alert, and repeated checks with the same state stay silent.
const { getDb } = require('./db');
const providerHealth = require('./provider-health');
const zeroConfigRepair = require('./zero-config-repair');
const telegram = require('./telegram');

const LABELS = { guard: 'Guard', pasarguard: 'PasarGuard' };

function ensureTable(db = getDb()) {
  db.exec(`CREATE TABLE IF NOT EXISTS health_alert_state (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    snapshot TEXT NOT NULL,
    updated_at INTEGER NOT NULL
  )`);
}

function providerStatus(provider) {
  const health = providerHealth.getHealth(provider);
  if (health.last_error) return 'error';
  if (health.last_success_at) return 'ok';
  return 'unknown';
}

function snapshot(now = Date.now()) {
  const db = getDb();
  const zeroPaid = zeroConfigRepair.listZeroConfigUsers(now)
    .filter((u) => u.account_type !== 'free').length;
  const erroredSubscriptions = Number(db.prepare(
    "SELECT COUNT(*) n FROM subscriptions WHERE enabled=1 AND last_error IS NOT NULL AND last_error<>''"
  ).get().n);
  return {
    guard: providerStatus('guard'),
    pasarguard: providerStatus('pasarguard'),
    zero_config_paid: zeroPaid,
    errored_subscriptions: erroredSubscriptions,
  };
}

function transitions(previous, current) {
  if (!previous) return [];
  const events = [];
  for (const provider of ['guard', 'pasarguard']) {
    if (previous[provider] !== 'error' && current[provider] === 'error') {
      events.push(`⚠️ <b>${LABELS[provider]}</b> دچار خطا شد.`);
    } else if (previous[provider] === 'error' && current[provider] === 'ok') {
      events.push(`✅ <b>${LABELS[provider]}</b> دوباره سالم شد.`);
    }
  }
  if (current.zero_config_paid > (previous.zero_config_paid || 0)) {
    events.push(`⚠️ کاربر پولی فعال بدون کانفیگ: <b>${current.zero_config_paid}</b> نفر.`);
  }
  if (current.errored_subscriptions > (previous.errored_subscriptions || 0)) {
    events.push(`⚠️ اشتراک‌های خطادار بیشتر شدند: <b>${current.errored_subscriptions}</b> مورد.`);
  }
  return events;
}

function readState(db = getDb()) {
  ensureTable(db);
  const row = db.prepare('SELECT snapshot FROM health_alert_state WHERE id=1').get();
  if (!row) return null;
  try { return JSON.parse(row.snapshot); } catch { return null; }
}

function writeState(value, now = Date.now(), db = getDb()) {
  ensureTable(db);
  db.prepare(`INSERT INTO health_alert_state(id,snapshot,updated_at) VALUES (1,?,?)
    ON CONFLICT(id) DO UPDATE SET snapshot=excluded.snapshot, updated_at=excluded.updated_at`)
    .run(JSON.stringify(value), now);
}

async function checkHealthAlerts(options = {}) {
  const now = options.now || Date.now();
  const current = options.snapshot || snapshot(now);
  const previous = readState();
  const events = transitions(previous, current);
  let sent = false;
  if (events.length) {
    const text = `🩺 <b>سلامت XNET</b>\n${events.join('\n')}`;
    const result = options.sendAlert
      ? await options.sendAlert(text)
      : await telegram.sendAdminAlert(text, options.telegram || {});
    sent = Boolean(result && result.ok);
    if (!sent && !(result && result.skipped)) {
      // Keep previous state so the transition is retried next check.
      return { ok: false, events, sent: false, current, previous };
    }
  }
  writeState(current, now);
  return { ok: true, events, sent, current, previous };
}

function startHealthAlerts(log = console.log, intervalMs = 5 * 60 * 1000) {
  let stopped = false;
  let timer = null;
  const schedule = (delayMs) => {
    if (stopped) return;
    timer = setTimeout(run, delayMs);
    timer.unref();
  };
  const run = async () => {
    if (stopped) return;
    try {
      const result = await checkHealthAlerts();
      if (result.sent) log(`[health-alerts] sent ${result.events.length} alert(s)`);
    } catch {
      log('[health-alerts] check failed');
    }
    schedule(intervalMs);
  };
  schedule(10000);
  return { stop() { stopped = true; if (timer) clearTimeout(timer); } };
}

module.exports = {
  ensureTable, snapshot, transitions, readState, writeState,
  checkHealthAlerts, startHealthAlerts,
};
