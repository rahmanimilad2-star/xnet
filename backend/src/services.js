'use strict';
const { getDb } = require('./db');

const GB = 1024 ** 3;

function getUsage(userId) {
  const db = getDb();
  const a = db.prepare(`SELECT COALESCE(SUM(MAX(up_bytes - base_up, 0)),0) AS up,
       COALESCE(SUM(MAX(down_bytes - base_down, 0)),0) AS down, MAX(updated_at) AS synced_at
     FROM user_server_usage WHERE user_id = ?`).get(userId);
  const b = db.prepare(`SELECT COALESCE(SUM(MAX(up_bytes - base_up, 0)),0) AS up,
       COALESCE(SUM(MAX(down_bytes - base_down, 0)),0) AS down, MAX(synced_at) AS synced_at,
       COALESCE(SUM(rate_up),0) AS rate_up, COALESCE(SUM(rate_down),0) AS rate_down
     FROM user_clients WHERE user_id = ?`).get(userId);
  const up = Number(a.up) + Number(b.up);
  const down = Number(a.down) + Number(b.down);
  return {
    up, down, used: up + down,
    synced_at: Math.max(a.synced_at || 0, b.synced_at || 0) || null,
    rate_up: Number(b.rate_up), rate_down: Number(b.rate_down),
  };
}

/** Aggregate recorded usage for every user in two grouped scans. Historical counters are retained. */
function getUsageTotalsByUser() {
  const db = getDb();
  const totals = new Map();
  const ensure = (id) => {
    if (!totals.has(id)) totals.set(id, { up: 0, down: 0, used: 0, synced_at: null, rate_up: 0, rate_down: 0 });
    return totals.get(id);
  };
  const usageRows = db.prepare(`SELECT user_id,
      COALESCE(SUM(MAX(up_bytes - base_up, 0)),0) AS up,
      COALESCE(SUM(MAX(down_bytes - base_down, 0)),0) AS down,
      MAX(updated_at) AS synced_at
    FROM user_server_usage GROUP BY user_id`).all();
  for (const row of usageRows) {
    const v = ensure(row.user_id); v.up += Number(row.up || 0); v.down += Number(row.down || 0);
    v.synced_at = Math.max(v.synced_at || 0, row.synced_at || 0) || null;
  }
  const clientRows = db.prepare(`SELECT user_id,
      COALESCE(SUM(MAX(up_bytes - base_up, 0)),0) AS up,
      COALESCE(SUM(MAX(down_bytes - base_down, 0)),0) AS down,
      MAX(synced_at) AS synced_at, COALESCE(SUM(rate_up),0) AS rate_up,
      COALESCE(SUM(rate_down),0) AS rate_down
    FROM user_clients GROUP BY user_id`).all();
  for (const row of clientRows) {
    const v = ensure(row.user_id); v.up += Number(row.up || 0); v.down += Number(row.down || 0);
    v.synced_at = Math.max(v.synced_at || 0, row.synced_at || 0) || null;
    v.rate_up += Number(row.rate_up || 0); v.rate_down += Number(row.rate_down || 0);
  }
  for (const v of totals.values()) v.used = v.up + v.down;
  return totals;
}

/**
 * Real per-user traffic for admin display (dashboard total). Source priority per user,
 * mirroring adminUserView/accountView so nothing is double-counted:
 * PasarGuard mapped usage > upstream subscription headers > recorded counters.
 * Display only: never feeds quota/status/access decisions.
 */
function getDisplayTrafficByUser(recordedTotals = getUsageTotalsByUser()) {
  const db = getDb();
  const traffic = new Map();
  for (const [id, v] of recordedTotals) traffic.set(id, v.used);

  const subRows = db.prepare(`
    SELECT ui.user_id, ui.upload_bytes, ui.download_bytes, s.user_ids
    FROM subscription_userinfo ui
    JOIN subscriptions s ON s.id = ui.subscription_id
    WHERE s.enabled = 1 AND s.scope = 'users'`).all();
  const subTotals = new Map();
  for (const row of subRows) {
    let ids; try { ids = JSON.parse(row.user_ids); } catch { continue; }
    if (!Array.isArray(ids) || ids.length !== 1 || Number(ids[0]) !== row.user_id) continue;
    subTotals.set(row.user_id, (subTotals.get(row.user_id) || 0) + Number(row.upload_bytes) + Number(row.download_bytes));
  }
  for (const [id, used] of subTotals) traffic.set(id, used);

  const pgRows = db.prepare(`
    SELECT u.user_id, u.used_traffic_bytes
    FROM pasarguard_usage u
    JOIN pasarguard_mappings m ON m.user_id = u.user_id
    WHERE CAST(m.pasarguard_user_id AS TEXT) = CAST(u.pasarguard_user_id AS TEXT)`).all();
  for (const row of pgRows) traffic.set(row.user_id, Number(row.used_traffic_bytes));

  return traffic;
}

function subscriptionStatus(user, usage, now = Date.now()) {
  if (user.status === 'blocked') return 'BLOCKED';
  if (user.expires_at && user.expires_at <= now) return 'EXPIRED';
  if (user.quota_bytes > 0 && usage.used >= user.quota_bytes) return 'QUOTA_EXCEEDED';
  return 'ACTIVE';
}

const STATUS_MESSAGES = {
  ACTIVE: 'اشتراک فعال است',
  BLOCKED: 'حساب شما مسدود شده است. با پشتیبانی تماس بگیرید.',
  EXPIRED: 'اعتبار اشتراک شما به پایان رسیده است.',
  QUOTA_EXCEEDED: 'حجم اشتراک شما تمام شده است.',
  NO_CONFIG: 'در حال حاضر سرور فعالی برای حساب شما تعریف نشده است.',
};

/** True only when a historical traffic counter exists for this user. */
function usageKnown(user) {
  return !!getDb().prepare('SELECT 1 FROM user_clients WHERE user_id=? LIMIT 1').get(user.id) ||
    !!getDb().prepare('SELECT 1 FROM user_server_usage WHERE user_id=? LIMIT 1').get(user.id);
}

/**
 * Display-only Subscription-Userinfo when XNET has no authoritative live traffic source (usage_known = false).
 * Present only when exactly one enabled subscription is assigned to exactly this user and a validated
 * header was stored by POST /api/v1/subscriptions/refresh. It never feeds status, access, quota_bytes,
 * used_bytes, remaining_bytes, expires_at or days_left: those stay governed by the panel.
 */
function upstreamUsage(user, known, now) {
  if (known) return null;
  const rows = require('./user-subscription-refresh').usageFor(user.id); // lazy: avoids a require cycle
  if (rows.length !== 1) return null; // legacy single-subscription display field
  const r = rows[0];
  const used = r.upload_bytes + r.download_bytes;
  const unlimited = r.total_bytes === 0;
  return {
    used_bytes: used,
    upload_bytes: r.upload_bytes,
    download_bytes: r.download_bytes,
    total_bytes: r.total_bytes,
    unlimited,
    remaining_bytes: unlimited ? null : Math.max(0, r.total_bytes - used),
    expire_at: r.expire_at,
    days_left: r.expire_at ? Math.max(0, Math.ceil((r.expire_at - now) / 86400000)) : null,
    updated_at: r.updated_at,
  };
}

/**
 * Authoritative volume for the Home chart. Priority is PasarGuard mapped
 * usage, then every exclusively-owned subscription header, then recorded
 * panel counters. No expiry/days or subscription names are included.
 */
function volumeUsage(user, usage, known, mapping, pg, pgValid) {
  if (mapping) {
    if (!pgValid) return { known: false, total_bytes: null, used_bytes: null, remaining_bytes: null, unlimited: false, source: 'pasarguard' };
    const total = Number(pg.data_limit_bytes);
    const used = Math.max(0, Number(pg.used_traffic_bytes) || 0);
    const unlimited = total === 0;
    return { known: true, total_bytes: unlimited ? null : total, used_bytes: used,
      remaining_bytes: unlimited ? null : Math.max(0, total - used), unlimited, source: 'pasarguard' };
  }
  const rows = require('./user-subscription-refresh').usageFor(user.id);
  if (rows.length) {
    const used = rows.reduce((sum, r) => sum + Number(r.upload_bytes || 0) + Number(r.download_bytes || 0), 0);
    const unlimited = rows.some((r) => Number(r.total_bytes) === 0);
    const total = rows.reduce((sum, r) => sum + Math.max(0, Number(r.total_bytes) || 0), 0);
    return { known: true, total_bytes: unlimited ? null : total, used_bytes: used,
      remaining_bytes: unlimited ? null : Math.max(0, total - used), unlimited, source: 'subscription' };
  }
  if (!known) return { known: false, total_bytes: null, used_bytes: null, remaining_bytes: null, unlimited: false, source: 'panel' };
  const total = Number(user.quota_bytes) || 0;
  const used = Math.max(0, Number(usage.used) || 0);
  const unlimited = total === 0;
  return { known: true, total_bytes: unlimited ? null : total, used_bytes: used,
    remaining_bytes: unlimited ? null : Math.max(0, total - used), unlimited, source: 'panel' };
}

function accountView(user, opts = {}) {
  const db = getDb();
  const usage = getUsage(user.id);
  const known = usageKnown(user);
  // PasarGuard is a display-only usage source for explicitly mapped users.
  // It must never determine local account status or VPN access.
  const mapping = db.prepare(
    'SELECT pasarguard_user_id FROM pasarguard_mappings WHERE user_id=?'
  ).get(user.id);
  const pg = mapping ? db.prepare(
    'SELECT pasarguard_user_id, data_limit_bytes, used_traffic_bytes, expire_at, synced_at FROM pasarguard_usage WHERE user_id=?'
  ).get(user.id) : null;
  const pgValid = !!(mapping && pg &&
    String(mapping.pasarguard_user_id) === String(pg.pasarguard_user_id));
  const status = subscriptionStatus(user, usage);
  const now = Date.now();

  const result = {
    id: user.id,
    username: user.username,
    account_type: user.account_type,
    status,
    status_message: STATUS_MESSAGES[status],
    quota_bytes: user.quota_bytes,
    unlimited: user.quota_bytes === 0,
    // Manual/subscription-only users retain the existing unknown-usage behavior.
    usage_known: known,
    used_bytes: usage.used,
    upload_bytes: usage.up,
    download_bytes: usage.down,
    remaining_bytes: user.quota_bytes === 0 ? null : Math.max(0, user.quota_bytes - usage.used),
    expires_at: user.expires_at,
    days_left: user.expires_at ? Math.max(0, Math.ceil((user.expires_at - now) / 86400000)) : null,
    usage_synced_at: usage.synced_at,
    rate_up_bps: usage.rate_up,
    rate_down_bps: usage.rate_down,
    last_connect_at: user.last_connect_at,
    // additive, optional; null when PasarGuard mapping governs display or no validated upstream data
    subscription_userinfo: mapping ? null : upstreamUsage(user, known, now),
    volume_usage: volumeUsage(user, usage, known, mapping, pg, pgValid),
  };

  if (mapping) {
    result.usage_known = pgValid;
    result.upload_bytes = null;
    result.download_bytes = null;
    result.used_bytes = pgValid ? pg.used_traffic_bytes : null;
    result.quota_bytes = pgValid ? pg.data_limit_bytes : null;
    result.unlimited = pgValid ? pg.data_limit_bytes === 0 : null;
    result.remaining_bytes = !pgValid || pg.data_limit_bytes === 0
      ? null
      : Math.max(0, pg.data_limit_bytes - pg.used_traffic_bytes);
    result.expires_at = pgValid ? pg.expire_at : null;
    result.days_left = pgValid && pg.expire_at
      ? Math.max(0, Math.ceil((pg.expire_at - now) / 86400000))
      : null;
    result.usage_synced_at = pgValid ? pg.synced_at : null;
  }

  if (!opts.admin) {
    // Home chart gets only total/used/remaining in volume_usage. Expiry,
    // days and legacy upstream details stay out of the user response.
    for (const k of ['quota_bytes','used_bytes','upload_bytes','download_bytes','remaining_bytes','expires_at','days_left','usage_synced_at']) delete result[k];
    result.subscription_userinfo = null;
    result.usage_known = result.volume_usage.known;
    result.unlimited = result.volume_usage.unlimited;
  }
  return result;
}

function allowedConfigs(user) {
  return getDb().prepare(`
    SELECT c.* FROM configs c
    WHERE c.enabled = 1 AND (
      c.scope = 'all'
      OR (c.scope = 'users'  AND EXISTS (SELECT 1 FROM config_users cu WHERE cu.config_id = c.id AND cu.user_id = ?))
      OR (c.scope = 'groups' AND ? IS NOT NULL AND EXISTS (SELECT 1 FROM config_groups cg WHERE cg.config_id = c.id AND cg.group_id = ?))
    )
    ORDER BY c.priority ASC, c.id ASC`).all(user.id, user.group_id, user.group_id);
}

function audit(actor, action, target, details, ip) {
  getDb().prepare('INSERT INTO audit_logs(actor,action,target,details,ip,created_at) VALUES (?,?,?,?,?,?)')
    .run(String(actor), action, target == null ? null : String(target), details ? JSON.stringify(details) : null, ip || null, Date.now());
}

module.exports = { GB, usageKnown, volumeUsage, getUsage, getUsageTotalsByUser, getDisplayTrafficByUser, subscriptionStatus, accountView, allowedConfigs, audit, STATUS_MESSAGES };
