'use strict';

const { getDb } = require('./db');
const { config } = require('./config');

const DEFAULTS = Object.freeze({
  user_token_ttl_hours: 720,
  admin_token_ttl_hours: 12,
  login_max_attempts: 5,
  login_window_minutes: 15,
  subscription_refresh_minutes: 60,
  subscription_allow_insecure_tls: false,
  public_url: config.publicUrl || '',
  default_quota_gb: 0,
  default_subscription_days: 0,
  sync_enabled: true,
  stats_interval_seconds: 300,
  free_registration_enabled: false,
  free_access_quota_gb: 5,
  free_access_days: 7,
  price_per_gb_toman: 15000,
  payment_card_number: '',
  payment_card_holder: '',
  support_telegram: '@rahmani208',
  app_latest_version: '4.3.2',
  app_latest_version_code: 98,
  app_update_mandatory: false,
  app_update_universal_url: '',
  app_update_lite_url: '',
  app_update_universal_sha256: '',
  app_update_lite_sha256: '',
  app_update_universal_size_bytes: 0,
  app_update_lite_size_bytes: 0,
  app_update_notes: '',
});

const BOOLEAN_KEYS = new Set([
  'subscription_allow_insecure_tls',
  'sync_enabled',
  'free_registration_enabled',
  'app_update_mandatory',
]);

// Settings that must be whole numbers (e.g. a price in Toman): a fractional
// value would produce fractional order amounts downstream.
const INTEGER_KEYS = new Set(['price_per_gb_toman', 'app_latest_version_code', 'app_update_universal_size_bytes', 'app_update_lite_size_bytes']);

// 16-digit card number with a valid Luhn check digit.
function isValidCardNumber(digits) {
  const s = String(digits ?? '');
  if (!/^\d{16}$/.test(s)) return false;
  let sum = 0;
  for (let i = 0; i < s.length; i++) {
    let d = s.charCodeAt(s.length - 1 - i) - 48;
    if (i % 2 === 1) { d *= 2; if (d > 9) d -= 9; }
    sum += d;
  }
  return sum % 10 === 0;
}

const NUMBER_RULES = {
  user_token_ttl_hours: [1, 87600],
  admin_token_ttl_hours: [1, 87600],
  login_max_attempts: [1, 1000],
  login_window_minutes: [1, 1440],
  subscription_refresh_minutes: [1, 43200],
  stats_interval_seconds: [60, 86400],
  default_quota_gb: [0, 1000000],
  default_subscription_days: [0, 36500],
  free_access_quota_gb: [0, 1000000],
  free_access_days: [1, 36500],
  price_per_gb_toman: [1, 10000000],
  app_latest_version_code: [0, 2100000000],
  app_update_universal_size_bytes: [0, 1000000000],
  app_update_lite_size_bytes: [0, 1000000000],
};

function ensureTable(db = getDb()) {
  db.exec(`
    CREATE TABLE IF NOT EXISTS settings (
      key        TEXT PRIMARY KEY,
      value      TEXT NOT NULL,
      updated_at INTEGER NOT NULL
    )
  `);

  const now = Date.now();
  const insert = db.prepare(
    'INSERT OR IGNORE INTO settings(key,value,updated_at) VALUES (?,?,?)'
  );

  for (const [key, value] of Object.entries(DEFAULTS)) {
    insert.run(key, encode(value), now);
  }
}

function encode(value) {
  if (typeof value === 'boolean') return value ? 'true' : 'false';
  return String(value ?? '');
}

function decode(key, value) {
  if (BOOLEAN_KEYS.has(key)) return /^(1|true|yes|on)$/i.test(String(value));
  if (Object.prototype.hasOwnProperty.call(NUMBER_RULES, key)) return Number(value);
  return String(value ?? '');
}

function getAll() {
  ensureTable();
  const rows = getDb().prepare('SELECT key,value FROM settings ORDER BY key').all();
  const out = { ...DEFAULTS };
  for (const row of rows) out[row.key] = decode(row.key, row.value);
  return out;
}

function get(key) {
  return getAll()[key];
}

function validate(key, value) {
  if (!Object.prototype.hasOwnProperty.call(DEFAULTS, key)) {
    throw new Error(`Unknown setting: ${key}`);
  }

  if (BOOLEAN_KEYS.has(key)) {
    if (typeof value !== 'boolean') throw new Error(`Invalid boolean setting: ${key}`);
    return value;
  }

  if (Object.prototype.hasOwnProperty.call(NUMBER_RULES, key)) {
    const n = Number(value);
    const [min, max] = NUMBER_RULES[key];
    if (!Number.isFinite(n) || n < min || n > max) {
      throw new Error(`Invalid numeric setting: ${key}`);
    }
    if (INTEGER_KEYS.has(key) &&
        ((typeof value !== 'number' && typeof value !== 'string') || !Number.isInteger(n))) {
      throw new Error('قیمت هر گیگ باید عدد صحیح تومان باشد');
    }
    return n;
  }

  if (key === 'public_url') {
    const s = String(value ?? '').trim();
    if (s.length > 2048) throw new Error('public_url is too long');
    if (s && !/^https?:\/\/[^\s]+$/i.test(s)) {
      throw new Error('public_url must be a valid http/https URL');
    }
    return s.replace(/\/+$/, '');
  }

  if (key === 'payment_card_number') {
    const digits = String(value ?? '')
      .replace(/[۰-۹]/g, (d) => String('۰۱۲۳۴۵۶۷۸۹'.indexOf(d)))
      .replace(/[٠-٩]/g, (d) => String('٠١٢٣٤٥٦٧٨٩'.indexOf(d)))
      .replace(/[\s-]/g, '');
    if (digits && !isValidCardNumber(digits)) throw new Error('شماره کارت نامعتبر است؛ باید ۱۶ رقم با رقم کنترلی صحیح باشد');
    return digits;
  }
  if (key === 'payment_card_holder') {
    const s = String(value ?? '').trim();
    if (s.length > 100) throw new Error('نام صاحب کارت طولانی است');
    return s;
  }
  if (key === 'support_telegram') {
    const s = String(value ?? '').trim().replace(/^@/, '');
    if (!/^[A-Za-z][A-Za-z0-9_]{4,31}$/.test(s)) throw new Error('آیدی تلگرام پشتیبانی نامعتبر است');
    return '@' + s;
  }

  if (key === 'app_latest_version') {
    const s = String(value ?? '').trim();
    if (s && !/^\d+\.\d+\.\d+$/.test(s)) throw new Error('نسخه اپ باید سه‌بخشی باشد، مثل 4.3.2');
    return s;
  }
  if (key === 'app_update_universal_url' || key === 'app_update_lite_url') {
    const s = String(value ?? '').trim();
    if (!s) return '';
    let url;
    try { url = new URL(s); } catch { throw new Error('لینک دانلود APK معتبر نیست'); }
    if (url.protocol !== 'https:' || !/\.apk$/i.test(url.pathname)) {
      throw new Error('لینک دانلود باید HTTPS و مستقیم به فایل APK باشد');
    }
    return s;
  }
  if (key === 'app_update_universal_sha256' || key === 'app_update_lite_sha256') {
    const s = String(value ?? '').trim().toLowerCase();
    if (s && !/^[a-f0-9]{64}$/.test(s)) throw new Error('SHA-256 فایل APK باید ۶۴ کاراکتر hex باشد');
    return s;
  }
  if (key === 'app_update_notes') return String(value ?? '').trim().slice(0, 1000);

  throw new Error(`Unsupported setting: ${key}`);
}

function update(values) {
  ensureTable();
  const db = getDb();
  const now = Date.now();
  const put = db.prepare(
    'INSERT INTO settings(key,value,updated_at) VALUES (?,?,?) ' +
    'ON CONFLICT(key) DO UPDATE SET value=excluded.value,updated_at=excluded.updated_at'
  );

  const changed = [];

  db.exec('BEGIN');
  try {
    for (const [key, raw] of Object.entries(values || {})) {
      if (!Object.prototype.hasOwnProperty.call(DEFAULTS, key)) continue;
      const value = validate(key, raw);
      put.run(key, encode(value), now);
      changed.push(key);
    }
    db.exec('COMMIT');
  } catch (e) {
    db.exec('ROLLBACK');
    throw e;
  }

  return { settings: getAll(), changed };
}

module.exports = {
  DEFAULTS,
  ensureTable,
  get,
  getAll,
  update,
  isValidCardNumber,
};
