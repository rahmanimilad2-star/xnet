'use strict';

const { getDb } = require('./db');
const sec = require('./security');

function normalizeBaseUrl(value) {
  let url;
  try {
    url = new URL(String(value || '').trim());
  } catch {
    throw new Error('آدرس پنل معتبر نیست');
  }

  if (
    url.protocol !== 'https:' ||
    !url.hostname ||
    url.username ||
    url.password ||
    url.search ||
    url.hash ||
    (url.pathname !== '/' && url.pathname !== '')
  ) {
    throw new Error('آدرس پنل باید HTTPS و فقط شامل دامنه باشد');
  }

  return url.origin;
}

function getStoredSettings() {
  return getDb().prepare(
    'SELECT base_url, api_key_enc, updated_at FROM pasarguard_settings WHERE id=1'
  ).get() || null;
}

async function requestUsers(baseUrl, apiKey) {
  const origin = normalizeBaseUrl(baseUrl);
  if (!apiKey || typeof apiKey !== 'string') {
    throw new Error('کلید API تنظیم نشده است');
  }

  let response;
  try {
    response = await fetch(`${origin}/api/users`, {
      method: 'GET',
      headers: {
        'X-Api-Key': apiKey,
        Accept: 'application/json',
      },
      signal: AbortSignal.timeout(10000),
      redirect: 'error',
    });
  } catch {
    throw new Error('ارتباط با PasarGuard برقرار نشد');
  }

  if (!response.ok) {
    await response.body?.cancel().catch(() => {});
    throw new Error(
      response.status === 401 || response.status === 403
        ? 'احراز هویت یا مجوز PasarGuard نامعتبر است'
        : `PasarGuard پاسخ HTTP ${response.status} داد`
    );
  }

  let payload;
  try {
    payload = await response.json();
  } catch {
    throw new Error('پاسخ PasarGuard معتبر نیست');
  }

  if (!payload || !Array.isArray(payload.users)) {
    throw new Error('ساختار پاسخ فهرست کاربران PasarGuard نامعتبر است');
  }

  return payload.users;
}

function safeExternalUser(raw) {
  if (!raw || (typeof raw.id !== 'string' && typeof raw.id !== 'number')) {
    throw new Error('شناسه کاربر PasarGuard نامعتبر است');
  }

  const id = String(raw.id).trim();
  if (!id || id.length > 200) {
    throw new Error('شناسه کاربر PasarGuard نامعتبر است');
  }

  const numeric = (value, field) => {
    if (
      value === null ||
      value === undefined ||
      typeof value === 'boolean' ||
      (typeof value === 'string' && value.trim() === '') ||
      (typeof value !== 'number' && typeof value !== 'string')
    ) {
      throw new Error(`فیلد ${field} در پاسخ PasarGuard نامعتبر است`);
    }
    const n = Number(value);
    if (!Number.isSafeInteger(n) || n < 0) {
      throw new Error(`فیلد ${field} در پاسخ PasarGuard نامعتبر است`);
    }
    return n;
  };
  const dataLimit = raw.data_limit === null ? 0 : numeric(raw.data_limit, 'data_limit');
  const usedTraffic = numeric(raw.used_traffic, 'used_traffic');

  let expireAt = null;
  if (raw.expire !== null && raw.expire !== undefined && raw.expire !== '') {
    const parsed = Date.parse(raw.expire);
    if (!Number.isFinite(parsed)) {
      throw new Error('تاریخ انقضای PasarGuard نامعتبر است');
    }
    expireAt = parsed;
  }

  return {
    id,
    status: typeof raw.status === 'string' ? raw.status.slice(0, 40) : null,
    data_limit_bytes: dataLimit,
    used_traffic_bytes: usedTraffic,
    expire_at: expireAt,
  };
}

async function listSafeUsers(baseUrl, apiKey) {
  const rawUsers = await requestUsers(baseUrl, apiKey);
  return rawUsers.map(safeExternalUser).map((u) => ({
    id: u.id,
    status: u.status,
    data_limit_bytes: u.data_limit_bytes,
    used_traffic_bytes: u.used_traffic_bytes,
    expire_at: u.expire_at,
  }));
}

async function testConnection(baseUrl, apiKey) {
  const users = await requestUsers(baseUrl, apiKey);
  return { ok: true, users_count: users.length };
}

async function syncMappedUsage() {
  const settings = getStoredSettings();
  if (!settings) throw new Error('تنظیمات PasarGuard ثبت نشده است');

  const apiKey = sec.decryptSecret(settings.api_key_enc);
  const users = await requestUsers(settings.base_url, apiKey);
  const normalized = users.map(safeExternalUser);
  const byId = new Map();
  for (const user of normalized) {
    if (byId.has(user.id)) {
      throw new Error('پاسخ PasarGuard دارای شناسه کاربر تکراری است');
    }
    byId.set(user.id, user);
  }

  const db = getDb();
  const mappings = db.prepare(
    'SELECT user_id, pasarguard_user_id FROM pasarguard_mappings'
  ).all();

  let synced = 0;
  let missing = 0;
  const now = Date.now();

  for (const mapping of mappings) {
    const external = byId.get(String(mapping.pasarguard_user_id));
    if (!external) {
      // Do not keep presenting stale usage after a mapped external account disappears.
      db.prepare(
        'DELETE FROM pasarguard_usage WHERE user_id=? AND pasarguard_user_id=?'
      ).run(mapping.user_id, String(mapping.pasarguard_user_id));
      missing++;
      continue;
    }

    db.prepare(`
      INSERT INTO pasarguard_usage (
        user_id, pasarguard_user_id, status, data_limit_bytes,
        used_traffic_bytes, expire_at, synced_at
      ) VALUES (?, ?, ?, ?, ?, ?, ?)
      ON CONFLICT(user_id) DO UPDATE SET
        pasarguard_user_id=excluded.pasarguard_user_id,
        status=excluded.status,
        data_limit_bytes=excluded.data_limit_bytes,
        used_traffic_bytes=excluded.used_traffic_bytes,
        expire_at=excluded.expire_at,
        synced_at=excluded.synced_at
    `).run(
      mapping.user_id,
      external.id,
      external.status,
      external.data_limit_bytes,
      external.used_traffic_bytes,
      external.expire_at,
      now
    );
    synced++;
  }

  return { synced, missing, synced_at: now };
}

module.exports = {
  normalizeBaseUrl,
  getStoredSettings,
  requestUsers,
  safeExternalUser,
  listSafeUsers,
  testConnection,
  syncMappedUsage,
};
