'use strict';
// Safe provider observability: categorized errors only. Never store API keys,
// response bodies, or raw upstream messages that could contain secrets.
const { getDb } = require('./db');

const PROVIDERS = new Set(['guard', 'pasarguard']);
const LABELS = { guard: 'Guard', pasarguard: 'PasarGuard' };

function ensureTable(db = getDb()) {
  db.exec(`CREATE TABLE IF NOT EXISTS provider_health (
    provider TEXT PRIMARY KEY,
    last_checked_at INTEGER,
    last_success_at INTEGER,
    last_error TEXT,
    last_error_kind TEXT,
    last_http_status INTEGER,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL
  )`);
}

function classifyError(error) {
  const message = String((error && error.message) || error || '');
  const httpMatch = message.match(/HTTP\s+(\d{3})/i);
  const httpStatus = httpMatch ? Number(httpMatch[1]) : null;
  let kind = 'unknown';
  if (httpStatus === 401 || httpStatus === 403 || /احراز هویت|مجوز|unauthorized|forbidden/i.test(message)) kind = 'auth';
  else if (httpStatus) kind = 'http';
  else if (/timeout|timed out|abort/i.test(message)) kind = 'timeout';
  else if (/certificate|tls|ssl|self.signed|unable to verify/i.test(message)) kind = 'tls';
  else if (/ساختار|معتبر نیست|نامعتبر|invalid|unexpected token|json/i.test(message)) kind = 'shape';
  else if (/decrypt|رمزگشایی|خواندن تنظیمات رمزگذاری/i.test(message)) kind = 'decrypt';
  else if (/fetch failed|network|econn|enotfound|eai_again|socket|ارتباط.*برقرار نشد|redirect/i.test(message)) kind = 'network';
  return { kind, httpStatus };
}

function safeMessage(provider, kind, httpStatus) {
  const label = LABELS[provider] || provider;
  const suffix = httpStatus ? ` (HTTP ${httpStatus})` : '';
  const messages = {
    auth: `احراز هویت یا مجوز ${label} نامعتبر است${suffix}`,
    http: `${label} پاسخ خطای HTTP داد${suffix}`,
    timeout: `اتصال به ${label} با تأخیر بیش از حد قطع شد`,
    tls: `بررسی گواهی TLS ${label} ناموفق بود`,
    shape: `ساختار پاسخ ${label} معتبر نیست`,
    decrypt: `خواندن تنظیمات رمزگذاری‌شده‌ی ${label} ناموفق بود`,
    network: `ارتباط شبکه با ${label} برقرار نشد`,
    unknown: `ارتباط با ${label} ناموفق بود`,
  };
  return messages[kind] || messages.unknown;
}

function recordSuccess(provider, now = Date.now()) {
  if (!PROVIDERS.has(provider)) return null;
  const db = getDb();
  ensureTable(db);
  db.prepare(`INSERT INTO provider_health
      (provider,last_checked_at,last_success_at,last_error,last_error_kind,last_http_status,consecutive_failures,updated_at)
      VALUES (?,?,?,NULL,NULL,NULL,0,?)
      ON CONFLICT(provider) DO UPDATE SET
        last_checked_at=excluded.last_checked_at,
        last_success_at=excluded.last_success_at,
        last_error=NULL,last_error_kind=NULL,last_http_status=NULL,
        consecutive_failures=0,updated_at=excluded.updated_at`)
    .run(provider, now, now, now);
  return getHealth(provider);
}

function recordFailure(provider, error, now = Date.now()) {
  if (!PROVIDERS.has(provider)) return null;
  const db = getDb();
  ensureTable(db);
  const { kind, httpStatus } = classifyError(error);
  const message = safeMessage(provider, kind, httpStatus);
  db.prepare(`INSERT INTO provider_health
      (provider,last_checked_at,last_success_at,last_error,last_error_kind,last_http_status,consecutive_failures,updated_at)
      VALUES (?,?,NULL,?,?,?,1,?)
      ON CONFLICT(provider) DO UPDATE SET
        last_checked_at=excluded.last_checked_at,
        last_error=excluded.last_error,
        last_error_kind=excluded.last_error_kind,
        last_http_status=excluded.last_http_status,
        consecutive_failures=provider_health.consecutive_failures+1,
        updated_at=excluded.updated_at`)
    .run(provider, now, message, kind, httpStatus, now);
  return getHealth(provider);
}

function getHealth(provider) {
  if (!PROVIDERS.has(provider)) return null;
  const db = getDb();
  ensureTable(db);
  const row = db.prepare('SELECT * FROM provider_health WHERE provider=?').get(provider);
  if (!row) {
    return {
      provider, last_checked_at: null, last_success_at: null, last_error: null,
      last_error_kind: null, last_http_status: null, consecutive_failures: 0,
    };
  }
  return {
    provider: row.provider,
    last_checked_at: row.last_checked_at,
    last_success_at: row.last_success_at,
    last_error: row.last_error,
    last_error_kind: row.last_error_kind,
    last_http_status: row.last_http_status,
    consecutive_failures: row.consecutive_failures,
  };
}

module.exports = { ensureTable, classifyError, safeMessage, recordSuccess, recordFailure, getHealth };
