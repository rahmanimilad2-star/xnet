'use strict';

const { getDb } = require('./db');

function normalizeBaseUrl(value) {
  let url;
  try {
    url = new URL(String(value || '').trim());
  } catch {
    throw new Error('آدرس Guard نامعتبر است');
  }

  if (
    url.protocol !== 'https:' ||
    url.username ||
    url.password ||
    url.search ||
    url.hash ||
    (url.pathname !== '/' && url.pathname !== '')
  ) {
    throw new Error('آدرس Guard باید HTTPS و فقط شامل دامنه باشد');
  }

  return url.origin;
}

function getStoredSettings() {
  return getDb().prepare(
    'SELECT base_url, api_key_enc, updated_at FROM guard_settings WHERE id=1'
  ).get() || null;
}

async function requestJson(baseUrl, apiKey, pathname) {
  const response = await fetch(
    `${normalizeBaseUrl(baseUrl)}${pathname}`,
    {
      method: 'GET',
      headers: {
        'X-API-Key': apiKey,
        Accept: 'application/json',
      },
      redirect: 'error',
      signal: AbortSignal.timeout(20000),
    }
  );

  if (!response.ok) {
    throw new Error(`Guard API HTTP ${response.status}`);
  }

  return response.json();
}

function safeSubscription(raw) {
  if (!raw || !Number.isSafeInteger(Number(raw.id))) return null;

  return {
    id: Number(raw.id),
    username: String(raw.username || ''),
    enabled: raw.enabled === true,
    activated: raw.activated === true,
    total_usage_raw: Number.isFinite(Number(raw.total_usage))
      ? Number(raw.total_usage) : null,
    limit_usage_raw: Number.isFinite(Number(raw.limit_usage))
      ? Number(raw.limit_usage) : null,
    limit_expire_raw: Number.isFinite(Number(raw.limit_expire))
      ? Number(raw.limit_expire) : null,
    expired_at: typeof raw.expired_at === 'string' ? raw.expired_at : null,
    last_online_at: typeof raw.last_online_at === 'string'
      ? raw.last_online_at : null,
  };
}

async function testConnection(baseUrl, apiKey) {
  const result = await requestJson(
    baseUrl,
    apiKey,
    '/api/subscriptions?page=1&limit=1'
  );

  if (!result || !Array.isArray(result.items)) {
    throw new Error('ساختار پاسخ Guard معتبر نیست');
  }

  return {
    connected: true,
    total: Number.isFinite(Number(result.total)) ? Number(result.total) : null,
  };
}

async function listSubscriptions(baseUrl, apiKey) {
  const all = [];
  const limit = 100;
  let page = 1;
  let total = null;

  while (page <= 100) {
    const result = await requestJson(
      baseUrl,
      apiKey,
      `/api/subscriptions?page=${page}&limit=${limit}`
    );

    if (!result || !Array.isArray(result.items)) {
      throw new Error('ساختار فهرست اشتراک‌های Guard معتبر نیست');
    }

    if (total === null && Number.isFinite(Number(result.total))) {
      total = Number(result.total);
    }

    all.push(...result.items.map(safeSubscription).filter(Boolean));

    if (
      result.items.length < limit ||
      (total !== null && all.length >= total)
    ) break;

    page++;
  }

  if (page > 100) {
    throw new Error('تعداد اشتراک‌های Guard از حد مجاز دریافت بیشتر است');
  }

  return all;
}

async function trafficBreakdown(baseUrl, apiKey, subscriptionId, range = '7d') {
  const allowed = ['6h', '12h', '24h', '7d', '30d'];
  if (!allowed.includes(range)) throw new Error('بازه آماری نامعتبر است');

  const query = new URLSearchParams({
    range,
    dimension: 'users',
    subscription_id: String(subscriptionId),
  });

  const result = await requestJson(
    baseUrl,
    apiKey,
    `/api/stats/traffic-breakdown?${query}`
  );

  const series = Array.isArray(result.series) ? result.series : [];
  const item = series.find((x) => String(x.id) === String(subscriptionId));

  return {
    usage_raw: item && Number.isFinite(Number(item.usage))
      ? Number(item.usage) : null,
    points: item && Array.isArray(item.points)
      ? item.points.map((p) => ({
          date: typeof p.date === 'string' ? p.date : null,
          usage_raw: Number.isFinite(Number(p.usage)) ? Number(p.usage) : null,
        }))
      : [],
  };
}

async function syncMappedUsage(baseUrl, apiKey) {
  const db = getDb();
  const mappings = db.prepare(`
    SELECT user_id, guard_subscription_id
    FROM guard_mappings ORDER BY user_id
  `).all();

  if (!mappings.length) return { synced: 0, missing: 0 };

  const subscriptions = await listSubscriptions(baseUrl, apiKey);
  const byId = new Map(subscriptions.map((item) => [item.id, item]));
  const updates = [];
  const missing = [];

  for (const mapping of mappings) {
    const subscription = byId.get(Number(mapping.guard_subscription_id));
    if (!subscription) {
      missing.push(Number(mapping.user_id));
      continue;
    }
    const traffic = await trafficBreakdown(baseUrl, apiKey, subscription.id, '7d');
    updates.push({ user_id: Number(mapping.user_id), subscription, traffic });
  }

  const now = Math.floor(Date.now() / 1000);
  db.exec('BEGIN IMMEDIATE');
  try {
    const upsert = db.prepare(`
      INSERT INTO guard_usage (
        user_id, guard_subscription_id, enabled, activated,
        total_usage_raw, limit_usage_raw, limit_expire_raw,
        expired_at, last_online_at, traffic_usage_raw, points_json, synced_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(user_id) DO UPDATE SET
        guard_subscription_id=excluded.guard_subscription_id,
        enabled=excluded.enabled, activated=excluded.activated,
        total_usage_raw=excluded.total_usage_raw,
        limit_usage_raw=excluded.limit_usage_raw,
        limit_expire_raw=excluded.limit_expire_raw,
        expired_at=excluded.expired_at,
        last_online_at=excluded.last_online_at,
        traffic_usage_raw=excluded.traffic_usage_raw,
        points_json=excluded.points_json,
        synced_at=excluded.synced_at
    `);

    for (const item of updates) {
      const sub = item.subscription;
      upsert.run(
        item.user_id, sub.id, sub.enabled ? 1 : 0, sub.activated ? 1 : 0,
        sub.total_usage_raw, sub.limit_usage_raw, sub.limit_expire_raw,
        sub.expired_at, sub.last_online_at, item.traffic.usage_raw,
        JSON.stringify(item.traffic.points), now
      );
    }

    const remove = db.prepare('DELETE FROM guard_usage WHERE user_id=?');
    for (const userId of missing) remove.run(userId);
    db.exec('COMMIT');
  } catch (error) {
    db.exec('ROLLBACK');
    throw error;
  }

  return { synced: updates.length, missing: missing.length };
}

module.exports = {
  normalizeBaseUrl,
  getStoredSettings,
  testConnection,
  listSubscriptions,
  trafficBreakdown,
  syncMappedUsage,
};
