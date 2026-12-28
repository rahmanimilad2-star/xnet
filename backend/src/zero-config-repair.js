'use strict';

const { getDb } = require('./db');
const { parseLink } = require('./links');
const settings = require('./settings');
const { allowedConfigs, audit, getUsage, subscriptionStatus } = require('./services');

const DAY_MS = 86400000;
let repairRunning = false;

function parseable(rows) {
  return rows.filter((row) => {
    try { parseLink(row.link); return true; } catch { return false; }
  });
}

function freePoolConfigs(db = getDb()) {
  return parseable(db.prepare(`
    SELECT p.id,p.name,p.country,p.link,p.protocol
    FROM free_access_pool_configs p
    JOIN free_access_sources s ON s.id=p.source_id AND s.enabled=1
    WHERE p.enabled=1 AND p.source_id IS NOT NULL
    ORDER BY p.id`).all());
}

function effectiveConfigState(user, now = Date.now(), pool = null) {
  if (user.account_type === 'free') {
    const assignment = getDb().prepare(
      'SELECT * FROM free_access_pool_assignments WHERE user_id=?'
    ).get(user.id);
    const configs = pool || freePoolConfigs();
    if (!assignment) return { count: 0, reason: 'free_assignment_missing', assignment: null };
    if (assignment.expires_at <= now) {
      return { count: 0, reason: 'free_assignment_expired', assignment };
    }
    if (!configs.length) return { count: 0, reason: 'free_pool_empty', assignment };
    return { count: configs.length, reason: null, assignment };
  }
  const configs = parseable(allowedConfigs(user));
  return {
    count: configs.length,
    reason: configs.length ? null : 'paid_no_assignment',
    assignment: null,
  };
}

function isActive(user, now = Date.now()) {
  return subscriptionStatus(user, getUsage(user.id), now) === 'ACTIVE';
}

function listZeroConfigUsers(now = Date.now()) {
  const pool = freePoolConfigs();
  return getDb().prepare('SELECT * FROM users ORDER BY id').all()
    .filter((user) => isActive(user, now))
    .map((user) => ({ user, state: effectiveConfigState(user, now, pool) }))
    .filter(({ state }) => state.count === 0)
    .map(({ user, state }) => ({
      id: user.id,
      username: user.username,
      account_type: user.account_type || 'paid',
      reason: state.reason,
      repairable: state.reason !== 'free_pool_empty',
    }));
}

function restorePaidSubscriptionLinks(db, userId) {
  const subscriptions = db.prepare(`
    SELECT id,user_ids FROM subscriptions
    WHERE enabled=1 AND scope='users'`).all()
    .filter((sub) => {
      try {
        const ids = JSON.parse(sub.user_ids || '[]');
        return Array.isArray(ids) && ids.map(Number).includes(userId);
      } catch { return false; }
    });
  let restored = 0;
  const insert = db.prepare(
    'INSERT OR IGNORE INTO config_users(config_id,user_id) VALUES (?,?)'
  );
  for (const sub of subscriptions) {
    const configs = parseable(db.prepare(`
      SELECT id,link FROM configs
      WHERE subscription_id=? AND enabled=1 AND scope='users'`).all(sub.id));
    for (const config of configs) restored += insert.run(config.id, userId).changes;
  }
  return restored;
}

function repairUser(userId, options = {}) {
  const now = options.now || Date.now();
  const db = getDb();
  db.exec('BEGIN IMMEDIATE');
  try {
    const user = db.prepare('SELECT * FROM users WHERE id=?').get(userId);
    if (!user) {
      db.exec('COMMIT');
      return { ok: false, repaired: false, reason: 'user_not_found', config_count: 0 };
    }
    if (!isActive(user, now)) {
      db.exec('COMMIT');
      return { ok: true, repaired: false, reason: 'user_not_active', config_count: 0 };
    }

    const before = effectiveConfigState(user, now);
    if (before.count > 0) {
      db.exec('COMMIT');
      return { ok: true, repaired: false, reason: 'already_has_configs', config_count: before.count };
    }

    let action = null;
    let restoredLinks = 0;
    if (user.account_type === 'free') {
      const pool = freePoolConfigs(db);
      if (!pool.length) {
        db.exec('COMMIT');
        return { ok: false, repaired: false, reason: 'free_pool_empty', config_count: 0 };
      }
      const selected = pool[0];
      const freeDays = Math.max(1, Number(settings.get('free_access_days')) || 7);
      const entitlementEnd = now + freeDays * DAY_MS;
      const assignmentExpiresAt = user.expires_at
        ? Math.min(user.expires_at, entitlementEnd)
        : entitlementEnd;
      db.prepare(`
        INSERT INTO free_access_pool_assignments
          (user_id,pool_config_id,config_name,country,link,protocol,assigned_at,expires_at)
        VALUES (?,?,?,?,?,?,?,?)
        ON CONFLICT(user_id) DO UPDATE SET
          pool_config_id=excluded.pool_config_id,
          config_name=excluded.config_name,
          country=excluded.country,
          link=excluded.link,
          protocol=excluded.protocol,
          assigned_at=excluded.assigned_at,
          expires_at=excluded.expires_at`).run(
        user.id, selected.id, selected.name, selected.country || '',
        selected.link, selected.protocol, now, assignmentExpiresAt
      );
      action = before.reason === 'free_assignment_expired'
        ? 'free_assignment_renewed'
        : 'free_assignment_created';
    } else {
      restoredLinks = restorePaidSubscriptionLinks(db, user.id);
      if (restoredLinks) action = 'paid_subscription_links_restored';
    }

    const after = effectiveConfigState(user, now);
    const repaired = after.count > 0;
    if (repaired && options.audit !== false) {
      audit(options.actor || 'system', 'user.zero_config_repaired', `user:${user.id}`, {
        account_type: user.account_type || 'paid',
        action,
        restored_links: restoredLinks,
        config_count: after.count,
      }, options.ip || null);
    }
    db.exec('COMMIT');
    return {
      ok: repaired,
      repaired,
      reason: repaired ? null : after.reason,
      action,
      restored_links: restoredLinks,
      config_count: after.count,
    };
  } catch (error) {
    db.exec('ROLLBACK');
    throw error;
  }
}

function repairAll(options = {}) {
  if (repairRunning) return { skipped: true, checked: 0, repaired: 0, remaining: 0, results: [] };
  repairRunning = true;
  try {
    const zero = listZeroConfigUsers(options.now || Date.now());
    const results = zero.map((entry) => ({
      user_id: entry.id,
      account_type: entry.account_type,
      ...repairUser(entry.id, options),
    }));
    return {
      skipped: false,
      checked: zero.length,
      repaired: results.filter((r) => r.repaired).length,
      remaining: results.filter((r) => !r.repaired).length,
      results,
    };
  } finally {
    repairRunning = false;
  }
}

function startZeroConfigRepair(log = console.log, intervalMs = 5 * 60 * 1000) {
  let stopped = false;
  let timer = null;
  const schedule = (delayMs) => {
    if (stopped) return;
    timer = setTimeout(run, delayMs);
    timer.unref();
  };
  const run = () => {
    if (stopped) return;
    try {
      const result = repairAll();
      if (result.repaired) {
        log(`[zero-config] repaired ${result.repaired} user(s); ${result.remaining} remaining`);
      }
    } catch (error) {
      log(`[zero-config] repair failed: ${error.message}`);
    }
    schedule(intervalMs);
  };
  schedule(5000);
  return {
    stop() {
      stopped = true;
      if (timer) clearTimeout(timer);
    },
  };
}

module.exports = {
  effectiveConfigState,
  freePoolConfigs,
  listZeroConfigUsers,
  repairAll,
  repairUser,
  startZeroConfigRepair,
};
