'use strict';
const { getDb } = require('./db');

const GB = 1024 ** 3;

// Legacy 3X-UI counters are retained in SQLite for recovery, but they are no longer
// authoritative: no XUI collector runs in the detached architecture. Do not show
// stale counters as live usage or enforce quota from them.
function getUsage(_userId) {
  return { up: 0, down: 0, used: 0, synced_at: null, rate_up: 0, rate_down: 0 };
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

/** No live traffic source is currently authoritative for the XNET account quota. */
function usageKnown(_user) {
  return false;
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
  if (rows.length !== 1) return null; // none, or several subscriptions that cannot be summed safely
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

function accountView(user) {
  const usage = getUsage(user.id);
  const known = usageKnown(user);
  const status = subscriptionStatus(user, usage);
  const now = Date.now();
  return {
    id: user.id,
    username: user.username,
    status,
    status_message: STATUS_MESSAGES[status],
    quota_bytes: user.quota_bytes,
    unlimited: user.quota_bytes === 0,
    // false for users who only have manual / subscription configs: the app shows «حجم نامشخص» and connecting stays allowed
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
    // additive, optional; null unless usage_known is false and validated upstream data exists
    subscription_userinfo: upstreamUsage(user, known, now),
  };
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

module.exports = { GB, usageKnown, getUsage, subscriptionStatus, accountView, allowedConfigs, audit, STATUS_MESSAGES };
