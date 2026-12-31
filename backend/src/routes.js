'use strict';
const { getDb, tx } = require('./db');
const { config } = require('./config');
const { Router, HttpError, v, USERNAME_RE, parseCookies } = require('./http');
const sec = require('./security');
const { parseLink, describeLink, LinkError } = require('./links');
const { GB, getUsage, getUsageTotalsByUser, getDisplayTrafficByUser, subscriptionStatus, accountView, allowedConfigs, audit, STATUS_MESSAGES } = require('./services');
const subs = require('./subscriptions');
const userSubs = require('./user-subscription-refresh');
const crypto = require('node:crypto');
const sessions = require('./sessions');
const settings = require('./settings');
const pg = require('./pasarguard');
const guardPanel = require('./guard');
const stats = require('./stats');
const providerHealth = require('./provider-health');
const zeroConfigRepair = require('./zero-config-repair');
const plans = require('./plans');
const https = require('node:https');
const http = require('node:http');
const dns = require('node:dns').promises;
const net = require('node:net');

const limiter = new sec.LoginLimiter(settings.get('login_max_attempts'), settings.get('login_window_minutes') * 60000);
const freeRegistrationAttempts = new Map();
function checkFreeRegistrationRate(ctx) {
  const key = String(ctx.ip || 'unknown');
  const now = Date.now();
  let entry = freeRegistrationAttempts.get(key);
  if (!entry || now - entry.startedAt >= 10 * 60 * 1000) { entry = { startedAt: now, count: 0 }; freeRegistrationAttempts.set(key, entry); }
  if (entry.count >= 3) throw new HttpError(429, 'REGISTRATION_RATE_LIMIT', 'تعداد ثبت‌نام از این اتصال بیش از حد مجاز است؛ ۱۰ دقیقه دیگر تلاش کنید');
  entry.count++;
}
setInterval(() => {
  limiter.sweep();
  const now = Date.now();
  for (const [key, entry] of freeRegistrationAttempts) if (now - entry.startedAt >= 10 * 60 * 1000) freeRegistrationAttempts.delete(key);
}, 60000).unref();

const CONFIG_SYNC_SECONDS = 300;
const ADMIN_COOKIE = 'admin_session';
settings.ensureTable();

// ------------------------------------------------------------------ auth
function bearer(req) {
  const h = req.headers.authorization || '';
  return h.startsWith('Bearer ') ? h.slice(7).trim() : null;
}
function requireUser(ctx) {
  const p = sec.verifyToken(bearer(ctx.req));
  if (!p || p.role !== 'user') throw new HttpError(401, 'UNAUTHORIZED', 'لطفاً دوباره وارد شوید');
  const user = getDb().prepare('SELECT * FROM users WHERE id=?').get(p.sub);
  if (!user || user.token_version !== p.tv) throw new HttpError(401, 'UNAUTHORIZED', 'نشست شما منقضی شده است. دوباره وارد شوید');
  // single device: the token must be the user's active server-side session
  if (!sessions.check(user, p, bearer(ctx.req))) throw new HttpError(401, 'UNAUTHORIZED', 'این حساب روی دستگاه دیگری فعال است. دوباره وارد شوید');
  getDb().prepare('UPDATE users SET last_seen_at=? WHERE id=?').run(Date.now(), user.id);
  ctx.user = user;
}
function requireAdmin(ctx) {
  const viaBearer = bearer(ctx.req);
  const token = viaBearer || parseCookies(ctx.req)[ADMIN_COOKIE];
  const p = sec.verifyToken(token);
  if (!p || p.role !== 'admin') throw new HttpError(401, 'UNAUTHORIZED', 'ورود مدیر لازم است');
  const admin = getDb().prepare('SELECT * FROM admins WHERE id=?').get(p.sub);
  if (!admin || admin.token_version !== p.tv) throw new HttpError(401, 'UNAUTHORIZED', 'نشست مدیر منقضی شده است');
  // CSRF defence for cookie-based sessions: custom header cannot be sent cross-site without CORS.
  if (!viaBearer && ctx.req.method !== 'GET' && ctx.req.headers['x-requested-with'] !== 'panel') {
    throw new HttpError(403, 'CSRF', 'درخواست نامعتبر');
  }
  ctx.admin = admin;
}

function requireReleaseRegistration(ctx) {
  const expected = String(config.releaseRegistrationToken || '');
  if (expected.length < 32) {
    throw new HttpError(503, 'RELEASE_REGISTRATION_DISABLED', 'ثبت خودکار نسخه فعال نیست');
  }
  const supplied = bearer(ctx.req) || '';
  // Compare fixed-length digests so neither token length nor prefix leaks
  // through timing. The token itself is never logged or returned.
  const digest = (value) => crypto.createHash('sha256').update(value).digest();
  if (!crypto.timingSafeEqual(digest(supplied), digest(expected))) {
    throw new HttpError(401, 'UNAUTHORIZED', 'مجوز ثبت نسخه معتبر نیست');
  }
}

function loginGuard(ctx, kind, username) {
  limiter.configure(
    settings.get('login_max_attempts'),
    settings.get('login_window_minutes') * 60000
  );
  const keys = [`${kind}:ip:${ctx.ip}`, `${kind}:u:${String(username).toLowerCase()}`];
  const wait = limiter.check(keys);
  if (wait > 0) throw new HttpError(429, 'TOO_MANY_ATTEMPTS', `تلاش‌های ناموفق زیاد بود. ${Math.ceil(wait / 60)} دقیقه دیگر تلاش کنید`, { retry_after: wait });
  return keys;
}

function cookieHeader(value, maxAgeS) {
  const secure = config.env === 'production' ? '; Secure' : '';
  return `${ADMIN_COOKIE}=${value}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${maxAgeS}${secure}`;
}

// ---------------------------------------------------------------- helpers
const gbToBytes = (gb) => Math.round(gb * GB);
function getUserOr404(id) {
  const u = getDb().prepare('SELECT * FROM users WHERE id=?').get(id);
  if (!u) throw new HttpError(404, 'NOT_FOUND', 'کاربر پیدا نشد');
  return u;
}
function getConfigOr404(id) {
  const c = getDb().prepare('SELECT * FROM configs WHERE id=?').get(id);
  if (!c) throw new HttpError(404, 'NOT_FOUND', 'کانفیگ پیدا نشد');
  return c;
}
function checkIdsExist(table, ids, label) {
  if (!ids || !ids.length) return;
  const rows = getDb().prepare(`SELECT id FROM ${table} WHERE id IN (${ids.map(() => '?').join(',')})`).all(...ids);
  if (rows.length !== ids.length) throw new HttpError(400, 'VALIDATION', `برخی ${label} وجود ندارند`);
}
function setConfigTargets(configId, userIds, groupIds) {
  const db = getDb();
  if (userIds) {
    db.prepare('DELETE FROM config_users WHERE config_id=?').run(configId);
    const ins = db.prepare('INSERT INTO config_users(config_id,user_id) VALUES (?,?)');
    for (const u of userIds) ins.run(configId, u);
  }
  if (groupIds) {
    db.prepare('DELETE FROM config_groups WHERE config_id=?').run(configId);
    const ins = db.prepare('INSERT INTO config_groups(config_id,group_id) VALUES (?,?)');
    for (const g of groupIds) ins.run(configId, g);
  }
}
function adminUserView(u) {
  const acc = accountView(u, { admin: true });
  const configIds = getDb().prepare('SELECT config_id FROM config_users WHERE user_id=?').all(u.id).map((r) => r.config_id);
  const pgMapped = !!getDb().prepare(
    'SELECT 1 FROM pasarguard_mappings WHERE user_id=?'
  ).get(u.id);
  const subscriptionUsage = pgMapped ? [] : userSubs.usageFor(u.id);
  const sub = subscriptionUsage[0] || null;
  const subscriptionUsed = sub ? sub.upload_bytes + sub.download_bytes : null;
  const subscriptionQuota = sub ? sub.total_bytes : null;
  const subscriptionUnlimited = sub ? subscriptionQuota === 0 : false;
  const subscriptionRemaining = sub && !subscriptionUnlimited
    ? Math.max(0, subscriptionQuota - subscriptionUsed)
    : null;

  return {
    ...acc,
    ...(sub ? {
      used_bytes: subscriptionUsed,
      quota_bytes: subscriptionQuota,
      remaining_bytes: subscriptionRemaining,
      unlimited: subscriptionUnlimited,
    } : {}),
    subscription_usage: sub ? {
      id: sub.id,
      name: sub.name,
      upload_bytes: sub.upload_bytes,
      download_bytes: sub.download_bytes,
      total_bytes: sub.total_bytes,
      used_bytes: subscriptionUsed,
      remaining_bytes: subscriptionRemaining,
      unlimited: subscriptionUnlimited,
      expire_at: sub.expire_at,
      updated_at: sub.updated_at,
    } : null,
    user_status: u.status, xui_email: u.xui_email, group_id: u.group_id, note: u.note,
    xui_clients: [], provision_error: null, // compatibility fields only; no external XUI calls
    device_session_active: sessions.status(u.id, u.token_version).active,
    device_session_expires_at: sessions.status(u.id, u.token_version).expires_at,
    config_ids: configIds, allowed_config_count: zeroConfigRepair.effectiveConfigState(u).count,
    online: (acc.rate_up_bps + acc.rate_down_bps) > 0,
    subscriptions: getDb().prepare("SELECT id,name,url,enabled,last_error,last_invalid_count,last_count FROM subscriptions WHERE scope='users' AND user_ids LIKE ?").all(`%${u.id}%`),
    last_login_at: u.last_login_at, last_seen_at: u.last_seen_at, created_at: u.created_at, updated_at: u.updated_at,
  };
}

function adminConfigView(c) {
  const db = getDb();
  let host = '';
  try { const p = parseLink(c.link); host = `${p.address}:${p.port}`; } catch { /* stored links are validated */ }
  return {
    id: c.id, name: c.name, country: c.country, link: c.link, protocol: c.protocol, endpoint: host,
    enabled: !!c.enabled, priority: c.priority, scope: c.scope, server_id: c.server_id, subscription_id: c.subscription_id || null, source: c.source || 'manual',
    user_ids: db.prepare('SELECT user_id FROM config_users WHERE config_id=?').all(c.id).map((r) => r.user_id),
    group_ids: db.prepare('SELECT group_id FROM config_groups WHERE config_id=?').all(c.id).map((r) => r.group_id),
    created_at: c.created_at, updated_at: c.updated_at,
  };
}
function validateLinkOr400(link) {
  try { return parseLink(link); } catch (e) {
    if (e instanceof LinkError) throw new HttpError(400, 'INVALID_LINK', `لینک نامعتبر: ${e.message}`);
    throw e;
  }
}

function isPublicIp(ip) {
  const v = net.isIP(ip);
  if (v === 4) {
    const a = ip.split('.').map(Number);
    return !(a[0] === 0 || a[0] === 10 || a[0] === 127 || a[0] >= 224 ||
      (a[0] === 169 && a[1] === 254) || (a[0] === 172 && a[1] >= 16 && a[1] <= 31) ||
      (a[0] === 192 && a[1] === 168) || (a[0] === 100 && a[1] >= 64 && a[1] <= 127));
  }
  if (v === 6) {
    const lower = ip.toLowerCase();
    if (lower.startsWith('::ffff:')) return isPublicIp(lower.slice(7));
    return lower !== '::1' && lower !== '::' && !/^(fc|fd|fe8|fe9|fea|feb)/i.test(lower);
  }
  return false;
}
function fetchSubscription(urlText) {
  return new Promise(async (resolve, reject) => {
    let u;
    try { u = new URL(urlText); } catch { return reject(new Error('آدرس اشتراک نامعتبر است')); }

    if (!['https:', 'http:'].includes(u.protocol) || u.username || u.password || !u.hostname)
      return reject(new Error('فقط لینک HTTP یا HTTPS معتبر پذیرفته می‌شود'));

    if (['localhost','localhost.localdomain'].includes(u.hostname.toLowerCase()) || u.hostname.endsWith('.local'))
      return reject(new Error('مقصد اشتراک مجاز نیست'));

    try {
      const addresses = await dns.lookup(u.hostname, { all: true, verbatim: true });
      if (!addresses.length || (config.env !== 'test' && addresses.some(x => !isPublicIp(x.address))))
        return reject(new Error('آدرس مقصد اشتراک عمومی و معتبر نیست'));

      const chosen = addresses[0];
      const transport = u.protocol === 'https:' ? https : http;
      const port = Number(u.port || (u.protocol === 'https:' ? 443 : 80));

      const req = transport.request({
        protocol: u.protocol, hostname: u.hostname, port,
        path: `${u.pathname}${u.search}`,
        method: 'GET', timeout: 15000, maxHeaderSize: 16384,
        headers: { 'User-Agent': 'v2rayNG/1.9.0', 'Accept': 'text/plain,*/*' },
        lookup: (_host, opts, cb) => {
          if (opts && opts.all) return cb(null, addresses.map(x => ({ address: x.address, family: x.family })));
          return cb(null, chosen.address, chosen.family);
        },
      }, res => {
        if (res.statusCode !== 200) {
          res.resume();
          return reject(new Error(`دریافت اشتراک ناموفق بود (HTTP ${res.statusCode})`));
        }
        if (res.headers.location) {
          res.resume();
          return reject(new Error('ریدایرکت اشتراک پذیرفته نمی‌شود؛ لینک نهایی را وارد کنید'));
        }
        let data = ''; let size = 0;
        res.setEncoding('utf8');
        res.on('data', chunk => {
          size += Buffer.byteLength(chunk);
          if (size > 1024 * 1024) req.destroy(new Error('حجم اشتراک بیش از ۱ مگابایت است'));
          else data += chunk;
        });
        res.on('end', () => resolve(data));
      });
      req.on('timeout', () => req.destroy(new Error('مهلت دریافت اشتراک تمام شد')));
      req.on('error', reject);
      req.end();
    } catch (e) { reject(e); }
  });
}
function decodeSubscriptionBody(body) {
  const raw = String(body || '').replace(/^\uFEFF/, '').trim();
  if (!raw) return '';
  if (/^(?:vless|vmess|trojan|ss|xrayoutbound):\/\//im.test(raw)) return raw;
  const compact = raw.replace(/\s+/g, '');
  if (!/^[A-Za-z0-9+/_=-]+$/.test(compact)) return raw;
  try { const decoded = Buffer.from(compact.replace(/-/g,'+').replace(/_/g,'/'), 'base64').toString('utf8').replace(/^\uFEFF/, '').trim(); return decoded || raw; }
  catch { return raw; }
}


function isSubscriptionMetadataName(name) {
  const n = String(name || '')
    .normalize('NFKC')
    .toLowerCase()
    .replace(/[\u200c\u200d\ufeff\s]+/g, ' ')
    .trim();

  if (!n) return false;

  const patterns = [
    /(?:remaining|remain|left)\s*(?:traffic|volume|data|quota|time|days?)?/i,
    /(?:traffic|volume|data|quota)\s*(?:remaining|left|used|limit|usage|total)/i,
    /(?:expire|expires|expiry|expiration|valid until|subscription info|subscription status)/i,
    /(?:upload|download|total|used)\s*[:=]\s*\d/i,
    /(?:traffic|volume|data|quota)\s*[:=]?\s*\d+(?:\.\d+)?\s*(?:gb|mb|tb|bytes?)/i,
    /(?:حجم|ترافیک|دیتا|مصرف)\s*(?:باقی\s*مانده|مانده|مصرف\s*شده|کل|مصرف)/i,
    /(?:زمان|مدت|اعتبار|اشتراک)\s*(?:باقی\s*مانده|مانده|انقضا|پایان|اعتبار)/i,
    /(?:باقی\s*مانده|مانده)\s*(?:حجم|ترافیک|دیتا|زمان|مدت|روز|ساعت)/i,
    /(?:انقضا|تاریخ\s*پایان|پایان\s*اشتراک|روز\s*باقی|ساعت\s*باقی)/i,
    /(?:رفع|انتهاء|متبقي)\s*(?:الحجم|البيانات|الوقت|الصلاحية)/i,
    /(?:volume|traffic|data|time)\s*:\s*\d/i,
    /(?:^|\b)(?:username|user\s*name|نام\s*کاربری)\s*[:=]/i,
    /(?:^|\b)(?:subscription|account)\s*(?:username|user|info|status)\s*[:=]/i,
    /(?:∞|unlimited)\s*(?:day|days|gb|mb|tb|traffic|volume|time)/i
  ];

  if (patterns.some(re => re.test(n))) return true;

  if (/[📊📈⏳⌛🕒🗓️]/u.test(n) &&
      /[:=|∞]|\b(?:day|days|gb|mb|tb|unlimited)\b/i.test(n)) {
    return true;
  }

  return false;
}

async function syncFreeAccessSource(sourceId, options = {}) {
  const db = getDb();
  const source = db.prepare('SELECT * FROM free_access_sources WHERE id=? AND enabled=1').get(sourceId);
  if (!source) return { skipped: true };
  const now = Date.now();
  try {
    const body = decodeSubscriptionBody(await fetchSubscription(source.url));
    const links = [...new Set(body.split(/[\r\n]+/).map(x => x.trim()).filter(x => /^(vless|vmess|trojan|ss|xrayoutbound):\/\//i.test(x)))];
    if (!links.length) throw new Error('هیچ کانفیگ پشتیبانی‌شده‌ای در اشتراک پیدا نشد');
    const parsed = [];
    for (const link of links.slice(0, 1000)) {
      try {
        const p = parseLink(link);
        const name = String(p.name || '').replace(/\u200c/g, ' ').trim();
        const normalizedName = name.toLowerCase().replace(/[\u200c\s]+/g, ' ').trim();
        if (isSubscriptionMetadataName(normalizedName)) continue;
        parsed.push({ link, protocol: p.protocol, name: (name || `${p.protocol.toUpperCase()} Free`).slice(0,100), key: crypto.createHash('sha256').update(link).digest('hex') });
      } catch { /* skip malformed/unsupported entries; retain last known good set if all fail */ }
    }
    if (!parsed.length) throw new Error('هیچ کانفیگ سالمی از اشتراک استخراج نشد');
    const existingEnabled = db.prepare(
      'SELECT COUNT(*) n FROM free_access_pool_configs WHERE source_id=? AND enabled=1'
    ).get(sourceId).n;
    if (!options.force && subs.isSevereDrop(existingEnabled, parsed.length)) {
      const error = new Error(
        `افت غیرعادی تعداد کانفیگ منبع رایگان (${parsed.length} از ${existingEnabled})؛ کانفیگ‌های قبلی حفظ شدند`
      );
      error.code = 'SEVERE_CONFIG_DROP';
      throw error;
    }
    const upsert = db.prepare(`INSERT INTO free_access_pool_configs
      (name,country,link,protocol,capacity,enabled,source_id,source_key,created_at,updated_at)
      VALUES (?,?,?, ?,1,1,?,?,?,?)
      ON CONFLICT(source_id,source_key) WHERE source_id IS NOT NULL DO UPDATE SET
        name=excluded.name,link=excluded.link,protocol=excluded.protocol,enabled=1,updated_at=excluded.updated_at`);
    const seen = new Set(parsed.map(x => x.key));
    db.exec('BEGIN IMMEDIATE');
    try {
      for (const x of parsed) upsert.run(x.name, '', x.link, x.protocol, sourceId, x.key, now, now);
      const existing = db.prepare('SELECT id,source_key FROM free_access_pool_configs WHERE source_id=?').all(sourceId);
      const disable = db.prepare('UPDATE free_access_pool_configs SET enabled=0,updated_at=? WHERE id=?');
      for (const row of existing) if (!seen.has(row.source_key)) disable.run(now, row.id);
      db.prepare(`UPDATE free_access_sources SET last_sync_at=?,last_success_at=?,last_error=NULL,config_count=?,updated_at=? WHERE id=?`)
        .run(now, now, parsed.length, now, sourceId);
      db.exec('COMMIT');
    } catch (e) { db.exec('ROLLBACK'); throw e; }
    zeroConfigRepair.repairAll();
    return { count: parsed.length };
  } catch (e) {
    db.prepare('UPDATE free_access_sources SET last_sync_at=?,last_error=?,updated_at=? WHERE id=?')
      .run(now, String(e.message || e).slice(0,500), now, sourceId);
    throw e;
  }
}
let freeSourceSyncRunning = false;
async function syncAllFreeAccessSources() {
  if (freeSourceSyncRunning) return;
  freeSourceSyncRunning = true;
  try {
    const ids = getDb().prepare('SELECT id FROM free_access_sources WHERE enabled=1').all().map(x => x.id);
    for (const id of ids) { try { await syncFreeAccessSource(id); } catch (e) { console.error(`[free-access] source ${id} sync failed: ${e.message}`); } }
    zeroConfigRepair.repairAll();
  } finally { freeSourceSyncRunning = false; }
}
setTimeout(() => { syncAllFreeAccessSources().catch(e => console.error('[free-access] initial sync:', e.message)); }, 5000).unref();
setInterval(() => { syncAllFreeAccessSources().catch(e => console.error('[free-access] scheduled sync:', e.message)); }, 30 * 60 * 1000).unref();
function parseConfigBody(b, partial) {
  const opt = { optional: partial };
  return {
    name: v.str(b.name, 'نام', { max: 100, optional: true }),
    country: v.str(b.country, 'کشور', { max: 64, optional: true }),
    enabled: v.bool(b.enabled, 'وضعیت', { optional: true }),
    priority: v.int(b.priority, 'اولویت', { min: 0, max: 100000, optional: true }),
    scope: v.oneOf(b.scope, 'دامنه تخصیص', ['all', 'groups', 'users'], { optional: true }),
    server_id: b.server_id === null ? null : v.int(b.server_id, 'سرور', { min: 1, optional: true }),
    user_ids: v.ids(b.user_ids, 'کاربران', { optional: true }),
    group_ids: v.ids(b.group_ids, 'گروه‌ها', { optional: true }),
    link: partial ? (b.link === undefined ? undefined : v.str(b.link, 'لینک', { min: 10, max: 32768 })) : v.str(b.link, 'لینک', { min: 10, max: 32768 }),
    _opt: opt,
  };
}

// ================================================================= router
const r = new Router();

// Generated per-user subscription feed. The token is stored in the existing subscriptions.url.
r.get('/api/v1/subscriptions/:token', (ctx) => {
  const token = String(ctx.params.token || '');
  if (!/^[a-f0-9]{48}$/i.test(token)) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  const sub = getDb().prepare('SELECT * FROM subscriptions WHERE url LIKE ? AND enabled=1').get(`%/api/v1/subscriptions/${token}`);
  if (!sub) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  const links = getDb().prepare('SELECT link FROM configs WHERE subscription_id=? AND enabled=1 ORDER BY priority,id').all(sub.id).map((x) => x.link);
  ctx.setHeader('Content-Type', 'text/plain; charset=utf-8');
  return Buffer.from(links.join('\n'), 'utf8').toString('base64');
});

r.get('/healthz', () => ({ ok: true, time: Date.now() }));

r.get('/api/v1/app-version', (ctx) => {
  // Release metadata is admin-controlled in panel settings. Short cache so a
  // newly published APK is visible quickly without hammering the panel.
  ctx.setHeader('Cache-Control', 'public, max-age=60, stale-while-revalidate=300');
  const s = settings.getAll();
  return {
    latest_version: s.app_latest_version || '',
    latest_version_code: Number(s.app_latest_version_code) || 0,
    mandatory: !!s.app_update_mandatory,
    channel_url: 'https://t.me/xnet3',
    universal: {
      url: s.app_update_universal_url || '',
      sha256: s.app_update_universal_sha256 || '',
      size_bytes: Number(s.app_update_universal_size_bytes) || 0,
    },
    lite: {
      url: s.app_update_lite_url || '',
      sha256: s.app_update_lite_sha256 || '',
      size_bytes: Number(s.app_update_lite_size_bytes) || 0,
    },
    notes: s.app_update_notes || '',
  };
});

// CI-only release registration. GitHub Actions calls this after the final
// universal APK has been published; it mirrors universal metadata into the
// legacy lite fields because only the universal APK is delivered now.
r.post('/api/internal/app-release', requireReleaseRegistration, (ctx) => {
  const version = String(ctx.body.version || '').trim();
  const versionCode = Number(ctx.body.version_code);
  const url = String(ctx.body.universal_url || '').trim();
  const sha256 = String(ctx.body.sha256 || '').trim().toLowerCase();
  const sizeBytes = Number(ctx.body.size_bytes);
  const notes = String(ctx.body.notes || '').trim();
  const mandatory = ctx.body.mandatory;

  if (!/^\d+\.\d+\.\d+$/.test(version) ||
      !Number.isInteger(versionCode) || versionCode < 1 ||
      !Number.isInteger(sizeBytes) || sizeBytes < 1 ||
      !/^[a-f0-9]{64}$/.test(sha256) ||
      typeof mandatory !== 'boolean') {
    throw new HttpError(400, 'VALIDATION', 'مشخصات نسخه نهایی کامل یا معتبر نیست');
  }

  const current = settings.getAll();
  const currentCode = Number(current.app_latest_version_code) || 0;
  if (versionCode < currentCode ||
      (versionCode === currentCode && current.app_latest_version &&
       current.app_latest_version !== version)) {
    throw new HttpError(409, 'RELEASE_DOWNGRADE', 'ثبت نسخه قدیمی‌تر از نسخه فعلی مجاز نیست');
  }

  let result;
  try {
    result = settings.update({
      app_latest_version: version,
      app_latest_version_code: versionCode,
      app_update_mandatory: mandatory,
      app_update_universal_url: url,
      app_update_lite_url: url,
      app_update_universal_sha256: sha256,
      app_update_lite_sha256: sha256,
      app_update_universal_size_bytes: sizeBytes,
      app_update_lite_size_bytes: sizeBytes,
      app_update_notes: notes,
    });
  } catch (e) {
    throw new HttpError(400, 'VALIDATION', e.message);
  }
  audit('ci:github-actions', 'app_release.registered', `app:${version}`, {
    version,
    version_code: versionCode,
    mandatory,
    size_bytes: sizeBytes,
  }, ctx.ip);
  return {
    ok: true,
    latest_version: result.settings.app_latest_version,
    latest_version_code: result.settings.app_latest_version_code,
    mandatory: result.settings.app_update_mandatory,
    universal: {
      url: result.settings.app_update_universal_url,
      sha256: result.settings.app_update_universal_sha256,
      size_bytes: result.settings.app_update_universal_size_bytes,
    },
    notes: result.settings.app_update_notes,
  };
});

// Public purchase catalogue: prices + card-to-card details set by admin in panel.
r.get('/api/v1/plans', (ctx) => {
  // Contains the live payment card/price: never serve a stale cached copy.
  ctx.setHeader('Cache-Control', 'no-store');
  return plans.publicPlans();
});
r.post('/api/v1/orders/intent', requireUser, (ctx) => {
  if (ctx.user.status === 'blocked') throw new HttpError(403, 'BLOCKED', STATUS_MESSAGES.BLOCKED);
  const hasCustom = ctx.body.quota_gb !== undefined || ctx.body.duration_days !== undefined;
  let order;
  if (hasCustom) {
    const quotaGb = Number(ctx.body.quota_gb);
    const durationDays = Number(ctx.body.duration_days);
    if (!plans.validateCustomPlan(quotaGb, durationDays)) {
      throw new HttpError(400, 'INVALID_CUSTOM_PLAN', 'حجم یا مدت انتخاب‌شده معتبر نیست؛ فهرست قیمت‌ها را به‌روز کنید');
    }
    order = plans.createOrderIntent(ctx.user.id, null, { quota_gb: quotaGb, duration_days: durationDays });
  } else {
    const planId = v.str(ctx.body.plan_id, 'پلن', { min: 1, max: 64 });
    order = plans.createOrderIntent(ctx.user.id, planId);
    if (!order) throw new HttpError(404, 'PLAN_NOT_FOUND', 'پلن پیدا نشد');
  }
  if (!order.reused) audit(`user:${ctx.user.username}`, 'order.intent_created', `order:${order.id}`, { code: order.code, plan_id: order.plan.id, plan_name: order.plan.name, quota_gb: order.plan.quota_gb, duration_days: order.plan.duration_days, amount_toman: order.amount_toman }, ctx.ip);
  return { order };
});
r.get('/api/admin/orders', requireAdmin, (ctx) => {
  const limit = ctx.query.get('limit');
  return {
    orders: plans.recentOrderIntents(limit === null ? 100 : Number(limit), {
      q: ctx.query.get('q') || '',
      status: ctx.query.get('status') || '',
    }),
    ...plans.publicPlans(),
    admin_plans: plans.allPlans(),
  };
});
function reviewOrderRoute(action) {
  return (ctx) => {
    const id = Number(ctx.params.id);
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'INVALID_ORDER', 'شناسه سفارش معتبر نیست');
    const note = ctx.body?.note === undefined ? '' : v.str(ctx.body.note, 'یادداشت بررسی', { max: 500, optional: true }) || '';
    const result = plans.reviewOrderIntent(id, action, ctx.admin.username, { note });
    let repair = null;
    if (action === 'approve') {
      // Safe/idempotent: restores dedicated subscription links if a newly paid
      // user has none. It never grants another entitlement.
      repair = zeroConfigRepair.repairUser(result.order.user_id, {
        actor: `admin:${ctx.admin.username}`, ip: ctx.ip,
      });
    }
    if (result.changed) {
      audit(`admin:${ctx.admin.username}`, `order.${action === 'approve' ? 'approved' : 'rejected'}`,
        `order:${result.order.id}`, {
          code: result.order.code, username: result.order.username,
          amount_toman: result.order.amount_toman, plan_name: result.order.plan_name,
          quota_gb: result.order.quota_gb, duration_days: result.order.duration_days,
          repair_ok: repair ? repair.ok : undefined,
          config_count: repair ? repair.config_count : undefined,
        }, ctx.ip);
    }
    const user = getDb().prepare('SELECT * FROM users WHERE id=?').get(result.order.user_id);
    return { ok: true, ...result, repair, user: user ? adminUserView(user) : null };
  };
}
r.post('/api/admin/orders/:id/approve', requireAdmin, reviewOrderRoute('approve'));
r.post('/api/admin/orders/:id/reject', requireAdmin, reviewOrderRoute('reject'));
r.get('/api/admin/purchase-plans', requireAdmin, () => plans.adminPurchaseConfig());
r.put('/api/admin/purchase-plans', requireAdmin, (ctx) => {
  const result = plans.replacePurchaseConfig(ctx.body);
  audit(`admin:${ctx.admin.username}`, 'admin.purchase_plans_replaced', null, { plans: result.plans.length, custom_durations: result.custom_durations.length }, ctx.ip);
  return result;
});
r.post('/api/admin/purchase-plans', requireAdmin, (ctx) => {
  const plan = plans.createPlan(ctx.body);
  audit(`admin:${ctx.admin.username}`, 'admin.purchase_plan_created', `plan:${plan.id}`, { name: plan.name }, ctx.ip);
  return { plan, ...plans.adminPurchaseConfig() };
});
r.put('/api/admin/purchase-plans/:id', requireAdmin, (ctx) => {
  const plan = plans.updatePlan(ctx.params.id, ctx.body);
  if (!plan) throw new HttpError(404, 'PLAN_NOT_FOUND', 'پلن پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'admin.purchase_plan_updated', `plan:${plan.id}`, { name: plan.name }, ctx.ip);
  return { plan, ...plans.adminPurchaseConfig() };
});
r.delete('/api/admin/purchase-plans/:id', requireAdmin, (ctx) => {
  if (!plans.deletePlan(ctx.params.id)) throw new HttpError(404, 'PLAN_NOT_FOUND', 'پلن پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'admin.purchase_plan_deleted', `plan:${ctx.params.id}`, null, ctx.ip);
  return { ok: true, ...plans.adminPurchaseConfig() };
});
r.put('/api/admin/custom-duration-pricing', requireAdmin, (ctx) => {
  plans.ensurePurchaseTables();
  const db = getDb();
  db.exec('BEGIN IMMEDIATE');
  let durations;
  try {
    durations = plans.replaceCustomDurations(ctx.body.durations, db);
    db.exec('COMMIT');
  } catch (e) {
    try { db.exec('ROLLBACK'); } catch { /* already closed */ }
    throw e;
  }
  audit(`admin:${ctx.admin.username}`, 'admin.custom_duration_pricing_updated', null, { durations: durations.length }, ctx.ip);
  return { custom_durations: durations, ...plans.adminPurchaseConfig() };
});

// ---------------------------------------------------------------- Free Access registration
r.post('/api/v1/auth/register', (ctx) => {
  const username = v.str(ctx.body.username, 'نام کاربری', { re: USERNAME_RE });
  const password = v.str(ctx.body.password, 'رمز عبور', { min: 8, max: 128 });
  checkFreeRegistrationRate(ctx);
  const keys = loginGuard(ctx, 'register', username);
  if (!settings.get('free_registration_enabled')) {
    limiter.fail(keys);
    throw new HttpError(403, 'REGISTRATION_DISABLED', 'ثبت‌نام رایگان در حال حاضر غیرفعال است');
  }

  const now = Date.now();
  const days = settings.get('free_access_days');
  const expiresAt = now + days * 86400000;
  const passwordHash = sec.hashPassword(password);
  let userId;
  let selectedConfigId;

  // Reserve a pool slot and create the user atomically. BEGIN IMMEDIATE prevents
  // concurrent registrations from exceeding a config's configured capacity.
  const db = getDb();
  db.exec('BEGIN IMMEDIATE');
  try {
    if (db.prepare('SELECT 1 FROM users WHERE username=? COLLATE NOCASE').get(username)) {
      throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
    }
    // Keep one assignment as the user's Free Access entitlement marker.
    // Config capacity is intentionally not used: all users share the active pool.
    const available = db.prepare(`
      SELECT p.id,p.name,p.country,p.link,p.protocol
      FROM free_access_pool_configs p
      JOIN free_access_sources s ON s.id=p.source_id AND s.enabled=1
      WHERE p.enabled=1 AND p.source_id IS NOT NULL
      ORDER BY p.id LIMIT 1
    `).get();
    if (!available) throw new HttpError(503, 'FREE_POOL_EMPTY', 'هیچ کانفیگ رایگان فعالی موجود نیست');

    const ins = db.prepare(`INSERT INTO users
      (username,password_hash,status,quota_bytes,expires_at,note,account_type,created_at,updated_at)
      VALUES (?,?,'active',0,?,'Free Access','free',?,?)`).run(username, passwordHash, expiresAt, now, now);
    userId = Number(ins.lastInsertRowid);
    selectedConfigId = available.id;
    db.prepare(`INSERT INTO free_access_pool_assignments
      (user_id,pool_config_id,config_name,country,link,protocol,assigned_at,expires_at)
      VALUES (?,?,?,?,?,?,?,?)`).run(
        userId, available.id, available.name, available.country || '',
        available.link, available.protocol, now, expiresAt
      );
    db.exec('COMMIT');
  } catch (e) {
    db.exec('ROLLBACK');
    if (e instanceof HttpError) throw e;
    if (String(e.message || '').includes('UNIQUE')) throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
    throw e;
  }

  limiter.reset(keys);
  const user = getDb().prepare('SELECT * FROM users WHERE id=?').get(userId);
  const issued = sessions.claim(userId,
    (sid, tv) => sec.signToken({ sub: userId, role: 'user', tv, sid }, settings.get('user_token_ttl_hours')),
    { ip: ctx.ip, userAgent: ctx.req.headers['user-agent'] });
  if (!issued) throw new HttpError(500, 'SESSION_FAILED', 'ساخت نشست کاربر ناموفق بود');
  getDb().prepare('UPDATE users SET last_login_at=?,last_seen_at=? WHERE id=?').run(now, now, userId);
  audit(`user:${username}`, 'user.free_registered', `user:${userId}`, { config_id: selectedConfigId, expires_at: expiresAt }, ctx.ip);
  return { token: issued.token, expires_at: issued.exp, account: accountView(user), free_access: { config_id: selectedConfigId } };
});

// ---------------------------------------------------------------- app API
r.post('/api/v1/auth/login', (ctx) => {
  const username = v.str(ctx.body.username, 'نام کاربری', { min: 1, max: 64 });
  const password = v.str(ctx.body.password, 'رمز عبور', { min: 1, max: 128 });
  const keys = loginGuard(ctx, 'user', username);
  const user = getDb().prepare('SELECT * FROM users WHERE username=?').get(username);
  const ok = sec.verifyPassword(password, user ? user.password_hash : sec.DUMMY_HASH);
  if (!user || !ok) {
    limiter.fail(keys);
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'نام کاربری یا رمز عبور اشتباه است');
  }
  limiter.reset(keys);
  if (user.status === 'blocked') throw new HttpError(403, 'BLOCKED', STATUS_MESSAGES.BLOCKED);
  // single device: atomically bind this login as the only active session (BEGIN IMMEDIATE + PK on user_id)
  const issued = sessions.claim(user.id,
    (sid, tv) => sec.signToken({ sub: user.id, role: 'user', tv, sid }, settings.get('user_token_ttl_hours')),
    { ip: ctx.ip, userAgent: ctx.req.headers['user-agent'] });
  if (!issued) {
    audit(`user:${user.username}`, 'user.login_rejected_active_device', null, null, ctx.ip);
    throw new HttpError(409, 'ALREADY_ACTIVE', 'این حساب در حال حاضر روی دستگاه دیگری فعال است. ابتدا از آن دستگاه خارج شوید');
  }
  getDb().prepare('UPDATE users SET last_login_at=?, last_seen_at=? WHERE id=?').run(Date.now(), Date.now(), user.id);
  return { token: issued.token, expires_at: issued.exp, account: accountView(user) };
});

// Release the device. Idempotent: an invalid/expired token simply gets { released: false }.
r.post('/api/v1/auth/logout', (ctx) => {
  const raw = bearer(ctx.req);
  const p = sec.verifyToken(raw);
  if (!p || p.role !== 'user') return { ok: true, released: false };
  const user = getDb().prepare('SELECT * FROM users WHERE id=?').get(p.sub);
  if (!user || user.token_version !== p.tv) return { ok: true, released: false };
  const released = sessions.release(user, p, raw);
  if (released) audit(`user:${user.username}`, 'user.logout', null, null, ctx.ip);
  return { ok: true, released };
});

r.get('/api/v1/account', requireUser, (ctx) => ({ account: accountView(ctx.user) }));
// No user/subscription id or URL from the client; ownership is resolved server-side.
r.post('/api/v1/subscriptions/refresh', requireUser, async (ctx) => {
  await userSubs.refreshUser(ctx.user.id, () => requireUser(ctx));
  return { ok: true };
});


r.get('/api/v1/usage', requireUser, (ctx) => {
  const a = accountView(ctx.user);
  return { status: a.status, unlimited: a.unlimited, volume_usage: a.volume_usage };
});

// Latest per-server load percent (cpu_percent from the newest monitoring row).
// The panel monitors a single VPS, so one load value applies to every config.
function latestLoadPercent() {
    try {
          const row = getDb().prepare('SELECT data_json FROM monitoring_latest ORDER BY collected_at DESC LIMIT 1').get();
          if (!row || !row.data_json) return null;
          const parsed = JSON.parse(row.data_json);
          const value = Number(parsed && parsed.cpu_percent);
          return Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : null;
    } catch {
          return null;
    }
}

      r.get('/api/v1/configs', requireUser, (ctx) => {
  const account = accountView(ctx.user);
          const loadPercent = latestLoadPercent();
  if (account.status !== 'ACTIVE') throw new HttpError(403, account.status, account.status_message, { account });
  const freeAssignment = getDb().prepare(`
    SELECT pool_config_id,config_name,country,link,protocol,assigned_at
    FROM free_access_pool_assignments WHERE user_id=? AND expires_at>?
  `).get(ctx.user.id, Date.now());
  const list = ctx.user.account_type === 'free'
    ? (freeAssignment
      ? getDb().prepare(`
          SELECT p.id,p.name,p.country,p.link,p.protocol,p.updated_at
          FROM free_access_pool_configs p
          JOIN free_access_sources s ON s.id=p.source_id AND s.enabled=1
          WHERE p.enabled=1 AND p.source_id IS NOT NULL
          ORDER BY p.id
        `).all().flatMap((c) => {
          try {
            const parsed = parseLink(c.link);
            return [{
              id: 1000000000 + Number(c.id),
              name: c.name,
              country: c.country,
              protocol: c.protocol,
              priority: 0,
              outbound: parsed.outbound,
              updated_at: c.updated_at,
            }];
          } catch (e) {
            console.warn('[Free Access] Skipping invalid config:', c.id, e.message);
            return [];
          }
        })
      : [])
    : allowedConfigs(ctx.user).map((c) => {
        const p = parseLink(c.link);
        return { id: c.id, name: c.name, country: c.country, protocol: c.protocol, priority: c.priority, outbound: p.outbound, updated_at: c.updated_at };
    });
for (const c of list) c.load_percent = loadP      e          rcent;i    f  (!list.length) throw new HttpError(404, 'NO_CONFIG', STATUS_MESSAGES.NO_CONFIG, { account });
          const version = list.map((c) => `${c.id}:${c.updated_at}`).join(',');
  return { account, support_telegram: settings.get('support_telegram'), configs: list, version: require('node:crypto').createHash('sha1').update(version).digest('hex'), sync_after_seconds: CONFIG_SYNC_SECONDS, subscription_usage: userSubs.usageFor(ctx.user.id).map((u) => ({ upload_bytes: u.upload_bytes, download_bytes: u.download_bytes, total_bytes: u.total_bytes, updated_at: u.updated_at })) };
});

r.post('/api/v1/events', requireUser, (ctx) => {
  const type = v.oneOf(ctx.body.type, 'نوع رویداد', ['connected', 'disconnected', 'failed']);
  const configId = v.int(ctx.body.config_id, 'کانفیگ', { min: 1, optional: true });
  if (type === 'connected') getDb().prepare('UPDATE users SET last_connect_at=? WHERE id=?').run(Date.now(), ctx.user.id);
  if (type === 'failed') audit(`user:${ctx.user.username}`, 'vpn.connect_failed', configId ? `config:${configId}` : null, { error: v.str(ctx.body.error, 'خطا', { max: 300, optional: true }) }, ctx.ip);
  return { ok: true };
});

// -------------------------------------------------------------- admin API
r.post('/api/admin/login', (ctx) => {
  const username = v.str(ctx.body.username, 'نام کاربری', { min: 1, max: 64 });
  const password = v.str(ctx.body.password, 'رمز عبور', { min: 1, max: 128 });
  const keys = loginGuard(ctx, 'admin', username);
  const admin = getDb().prepare('SELECT * FROM admins WHERE username=?').get(username);
  const ok = sec.verifyPassword(password, admin ? admin.password_hash : sec.DUMMY_HASH);
  if (!admin || !ok) {
    limiter.fail(keys);
    audit(`admin:${username}`, 'admin.login_failed', null, null, ctx.ip);
    throw new HttpError(401, 'INVALID_CREDENTIALS', 'نام کاربری یا رمز عبور اشتباه است');
  }
  limiter.reset(keys);
  const { token, exp } = sec.signToken({ sub: admin.id, role: 'admin', tv: admin.token_version }, settings.get('admin_token_ttl_hours'));
  audit(`admin:${admin.username}`, 'admin.login', null, null, ctx.ip);
  ctx.setHeader('Set-Cookie', cookieHeader(token, settings.get('admin_token_ttl_hours') * 3600));
  return { username: admin.username, expires_at: exp };
});
r.post('/api/admin/logout', requireAdmin, (ctx) => {
  // Revoke all admin sessions for this account.
  getDb().prepare('UPDATE admins SET token_version = token_version + 1 WHERE id=?').run(ctx.admin.id);
  ctx.setHeader('Set-Cookie', cookieHeader('', 0));
  return { ok: true };
});
r.get('/api/admin/me', requireAdmin, (ctx) => ({ username: ctx.admin.username }));
r.get('/api/admin/settings', requireAdmin, () => ({
  settings: settings.getAll(),
}));

r.put('/api/admin/settings', requireAdmin, (ctx) => {
  const allowed = [
    'user_token_ttl_hours',
    'admin_token_ttl_hours',
    'login_max_attempts',
    'login_window_minutes',
    'subscription_refresh_minutes',
    'subscription_allow_insecure_tls',
    'public_url',
    'default_quota_gb',
    'default_subscription_days',
    'sync_enabled',
    'price_per_gb_toman',
    'payment_card_number',
    'payment_card_holder',
    'support_telegram',
    'app_latest_version',
    'app_latest_version_code',
    'app_update_mandatory',
    'app_update_universal_url',
    'app_update_lite_url',
    'app_update_universal_sha256',
    'app_update_lite_sha256',
    'app_update_universal_size_bytes',
    'app_update_lite_size_bytes',
    'app_update_notes',
  ];

  const values = {};
  for (const key of allowed) {
    if (Object.prototype.hasOwnProperty.call(ctx.body, key)) {
      values[key] = ctx.body[key];
    }
  }

  try {
    const result = settings.update(values);
    audit(`admin:${ctx.admin.username}`, 'admin.settings_updated', null, {
      changed: result.changed,
    }, ctx.ip);
    return result;
  } catch (e) {
    throw new HttpError(400, 'VALIDATION', e.message);
  }
});

r.post('/api/admin/password', requireAdmin, (ctx) => {
  const cur = v.str(ctx.body.current_password, 'رمز فعلی', { min: 1, max: 128 });
  const next = v.str(ctx.body.new_password, 'رمز جدید', { min: 10, max: 128 });
  if (!sec.verifyPassword(cur, ctx.admin.password_hash)) throw new HttpError(400, 'INVALID_CREDENTIALS', 'رمز فعلی اشتباه است');
  getDb().prepare('UPDATE admins SET password_hash=?, token_version=token_version+1 WHERE id=?').run(sec.hashPassword(next), ctx.admin.id);
  audit(`admin:${ctx.admin.username}`, 'admin.password_changed', null, null, ctx.ip);
  ctx.setHeader('Set-Cookie', cookieHeader('', 0));
  return { ok: true };
});

r.get('/api/admin/dashboard', requireAdmin, () => {
  const db = getDb();
  const users = db.prepare(
    'SELECT id,username,account_type,group_id,status,quota_bytes,expires_at,last_seen_at,last_connect_at FROM users'
  ).all();
  const counts = { total: users.length, ACTIVE: 0, BLOCKED: 0, EXPIRED: 0, QUOTA_EXCEEDED: 0, online: 0, connected_24h: 0 };
  let traffic = 0; const now = Date.now();
  const usageByUser = getUsageTotalsByUser();
  const trafficByUser = getDisplayTrafficByUser(usageByUser);
  for (const u of users) {
    const usage = usageByUser.get(u.id) || { up: 0, down: 0, used: 0, synced_at: null, rate_up: 0, rate_down: 0 };
    traffic += trafficByUser.get(u.id) || 0;
    const status = subscriptionStatus(u, usage);
    counts[status]++;
    if (u.last_seen_at && now - u.last_seen_at < 10 * 60000) counts.online++;
    if (u.last_connect_at && now - u.last_connect_at < 86400000) counts.connected_24h++;
  }
  const zeroConfigUsers = zeroConfigRepair.listZeroConfigUsers(now);
  const cfg = db.prepare('SELECT COUNT(*) total, SUM(enabled) enabled FROM configs').get();
  const erroredSubscriptions = db.prepare(`
    SELECT s.id,s.name,s.url,s.last_error,s.last_fetch_at,s.last_success_at,
           COALESCE(s.consecutive_failures,0) consecutive_failures,
           (SELECT COUNT(*) FROM configs c WHERE c.subscription_id=s.id) config_count,
           (SELECT COUNT(*) FROM configs c WHERE c.subscription_id=s.id AND c.enabled=1) enabled_config_count
    FROM subscriptions s
    WHERE s.enabled=1 AND s.last_error IS NOT NULL AND s.last_error<>''
    ORDER BY s.last_fetch_at DESC, s.id`).all().map((s) => ({
      id: s.id, name: s.name,
      host: (() => { try { return new URL(s.url).hostname; } catch { return null; } })(),
      last_error: s.last_error, last_fetch_at: s.last_fetch_at,
      last_success_at: s.last_success_at, consecutive_failures: s.consecutive_failures,
      config_count: s.config_count, enabled_config_count: s.enabled_config_count,
    }));
  const erroredSubscriptionConfigs = erroredSubscriptions
    .reduce((n, s) => n + Number(s.enabled_config_count || 0), 0);
  const erroredFreeSources = db.prepare(`
    SELECT id,name,url,last_error,last_sync_at,last_success_at,config_count
    FROM free_access_sources
    WHERE enabled=1 AND last_error IS NOT NULL AND last_error<>''
    ORDER BY last_sync_at DESC, id`).all().map((s) => ({
      id: s.id, name: s.name,
      host: (() => { try { return new URL(s.url).hostname; } catch { return null; } })(),
      last_error: s.last_error, last_sync_at: s.last_sync_at,
      last_success_at: s.last_success_at, config_count: s.config_count,
    }));
  const providerStatus = (provider, configured, mappingTable) => ({
    configured: !!configured,
    mapping_count: Number(db.prepare(`SELECT COUNT(*) n FROM ${mappingTable}`).get().n),
    health: providerHealth.getHealth(provider),
  });
  return {
    users: counts,
    total_traffic_bytes: traffic,
    configs: {
      total: cfg.total,
      enabled: cfg.enabled || 0,
      healthy_enabled: Math.max(0, (cfg.enabled || 0) - erroredSubscriptionConfigs),
      errored_subscription_configs: erroredSubscriptionConfigs,
    },
    health: {
      zero_config_users: zeroConfigUsers,
      zero_config_count: zeroConfigUsers.length,
      zero_config_paid_count: zeroConfigUsers.filter((u) => u.account_type !== 'free').length,
      zero_config_free_count: zeroConfigUsers.filter((u) => u.account_type === 'free').length,
      errored_subscriptions: erroredSubscriptions,
      errored_subscription_count: erroredSubscriptions.length,
      errored_free_sources: erroredFreeSources,
      errored_free_source_count: erroredFreeSources.length,
      providers: {
        guard: providerStatus('guard', guardPanel.getStoredSettings(), 'guard_mappings'),
        pasarguard: providerStatus('pasarguard', pg.getStoredSettings(), 'pasarguard_mappings'),
      },
    },
  };
});

// ---- users
r.get('/api/admin/users', requireAdmin, (ctx) => {
  const q = (ctx.query.get('q') || '').trim();
  const limitRaw = ctx.query.get('limit');
  const limit = limitRaw === null ? null : Math.max(1, Math.min(100, Number.parseInt(limitRaw, 10) || 6));
  const rows = q
    ? getDb().prepare("SELECT * FROM users WHERE username LIKE ? ESCAPE '\\' OR note LIKE ? ESCAPE '\\' ORDER BY id DESC").all(...Array(2).fill(`%${q.replace(/[%_\\]/g, '\\$&')}%`))
    : limit
      ? getDb().prepare('SELECT * FROM users ORDER BY id DESC LIMIT ?').all(limit)
      : getDb().prepare('SELECT * FROM users ORDER BY id DESC').all();
  return { users: rows.map(adminUserView) };
});
r.get('/api/admin/users/:id', requireAdmin, (ctx) => ({ user: adminUserView(getUserOr404(+ctx.params.id)) }));

function parseUserBody(b, partial) {
  const opt = { optional: partial };
  const out = {
    username: v.str(b.username, 'نام کاربری', { re: USERNAME_RE, ...opt }),
    password: v.str(b.password, 'رمز عبور', { min: 6, max: 128, ...opt }),
    status: v.oneOf(b.status, 'وضعیت', ['active', 'blocked'], { optional: true }),
    quota_gb: v.num(b.quota_gb, 'حجم (GB)', { min: 0, max: 1e6, optional: true }),
    expires_at: b.expires_at === null ? null : v.int(b.expires_at, 'تاریخ انقضا', { min: 0, optional: true }),
    days: v.int(b.days, 'تعداد روز', { min: 0, max: 36500, optional: true }),
    group_id: b.group_id === null ? null : v.int(b.group_id, 'گروه', { min: 1, optional: true }),
    note: v.str(b.note, 'یادداشت', { max: 500, optional: true }),
    config_ids: v.ids(b.config_ids, 'کانفیگ‌ها', { optional: true }),
  };
  if (out.group_id) checkIdsExist('groups', [out.group_id], 'گروه‌ها');
  checkIdsExist('configs', out.config_ids, 'کانفیگ‌ها');
  return out;
}

async function assignUserDirectLinks(user, rawText) {
  const out = { configs: 0, subscriptions: 0, errors: [] };
  if (!rawText || typeof rawText !== 'string' || !rawText.trim()) return out;
  const tokens = rawText.split(/\r?\n/).map((t) => t.trim()).filter(Boolean);
  const now = Date.now();
  const db = getDb();
  for (const [i, t] of tokens.entries()) {
    if (/^https?:\/\//i.test(t)) {
      try {
        const u = new URL(t);
        if (!u.hostname) throw new Error('آدرس نامعتبر است');
        const res = db.prepare(`INSERT INTO subscriptions(name,url,country,priority,scope,user_ids,group_ids,enabled,created_at,updated_at)
          VALUES (?,?,?,?,?,'users',?,'[]',1,?,?)`).run(`Sub · ${user.username}${tokens.length > 1 ? ' ' + (i + 1) : ''}`, t, '', 100 + i, JSON.stringify([user.id]), now, now);
        const subRow = db.prepare('SELECT * FROM subscriptions WHERE id=?').get(Number(res.lastInsertRowid));
        const ref = typeof userSubs !== 'undefined' && userSubs.refreshUserSubscription
          ? await userSubs.refreshUserSubscription(subRow, user.id)
          : await subs.refreshSubscription(subRow);
        if (ref && ref.ok === false) out.errors.push(ref.error || 'خطا');
        out.subscriptions++;
      } catch (e) { out.errors.push(e.message); }
    } else {
      try {
        const parsed = parseLink(t);
        const cid = tx((d) => {
          const r = d.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,server_id,source,created_at,updated_at)
            VALUES (?,?,?,?,1,?,'users',NULL,'manual',?,?)`).run(parsed.name || `${user.username}-${parsed.protocol}`, '', t, parsed.protocol, 100 + i, now, now);
          const id = Number(r.lastInsertRowid);
          d.prepare('INSERT OR IGNORE INTO config_users(config_id,user_id) VALUES (?,?)').run(id, user.id);
          return id;
        });
        if (cid) out.configs++;
      } catch (e) { out.errors.push(e.message); }
    }
  }
  return out;
}

function userAssignConfigs(userId, configIds) {
  const db = getDb();
  db.prepare('DELETE FROM config_users WHERE user_id=?').run(userId);
  const ins = db.prepare('INSERT INTO config_users(config_id,user_id) VALUES (?,?)');
  for (const c of configIds) ins.run(c, userId);
}

r.post('/api/admin/users', requireAdmin, async (ctx) => {
  const b = parseUserBody(ctx.body, false);
  if (getDb().prepare('SELECT 1 FROM users WHERE username=?').get(b.username)) throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
  const now = Date.now();

  const quotaGb = b.quota_gb !== undefined
    ? b.quota_gb
    : settings.get('default_quota_gb');

  let expires;
  if (b.expires_at !== undefined) {
    expires = b.expires_at;
  } else if (b.days !== undefined) {
    expires = b.days ? now + b.days * 86400000 : null;
  } else {
    const defaultDays = settings.get('default_subscription_days');
    expires = defaultDays ? now + defaultDays * 86400000 : null;
  }

  const id = tx((db) => {
    const res = db.prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,group_id,note,created_at,updated_at)
      VALUES (?,?,?,?,?,?,?,?,?)`).run(b.username, sec.hashPassword(b.password), b.status || 'active', gbToBytes(quotaGb), expires, b.group_id ?? null, b.note || '', now, now);
    const uid = Number(res.lastInsertRowid);
    if (b.config_ids) userAssignConfigs(uid, b.config_ids);
    return uid;
  });
  audit(`admin:${ctx.admin.username}`, 'user.create', `user:${id}`, { username: b.username }, ctx.ip);
  ctx.status = 201;
  const direct_links = await assignUserDirectLinks(getUserOr404(id), ctx.body.direct_links);
  return { user: adminUserView(getUserOr404(id)), direct_links, provision: { created: [], errors: [], skipped: true } };
});

r.put('/api/admin/users/:id', requireAdmin, async (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const b = parseUserBody(ctx.body, true);
  const db = getDb();
  if (b.username && b.username.toLowerCase() !== u.username.toLowerCase() && db.prepare('SELECT 1 FROM users WHERE username=?').get(b.username)) throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
  const set = []; const vals = []; const changed = [];
  const put = (col, val) => { set.push(`${col}=?`); vals.push(val); changed.push(col); };
  if (b.username !== undefined) put('username', b.username);
  if (b.password !== undefined) { put('password_hash', sec.hashPassword(b.password)); set.push('token_version=token_version+1'); }
  if (b.status !== undefined) put('status', b.status);
  if (b.quota_gb !== undefined) put('quota_bytes', gbToBytes(b.quota_gb));
  if (b.expires_at !== undefined) put('expires_at', b.expires_at);
  else if (b.days !== undefined) put('expires_at', b.days ? Date.now() + b.days * 86400000 : null);
  if (b.group_id !== undefined) put('group_id', b.group_id);
  if (b.note !== undefined) put('note', b.note);
  tx(() => {
    if (set.length) db.prepare(`UPDATE users SET ${set.join(',')}, updated_at=? WHERE id=?`).run(...vals, Date.now(), u.id);
    if (b.config_ids) userAssignConfigs(u.id, b.config_ids);
  });
  audit(`admin:${ctx.admin.username}`, 'user.update', `user:${u.id}`, { fields: changed.concat(b.config_ids ? ['config_ids'] : []) }, ctx.ip);
  const direct_links = await assignUserDirectLinks(getUserOr404(u.id), ctx.body.direct_links);
  return { user: adminUserView(getUserOr404(u.id)), direct_links, xui_errors: [] };
});

r.post('/api/admin/users/:id/renew', requireAdmin, async (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const addDays = v.int(ctx.body.add_days, 'روز اضافه', { min: 0, max: 36500, optional: true }) || 0;
  const addGb = v.num(ctx.body.add_gb, 'حجم اضافه', { min: 0, max: 1e6, optional: true }) || 0;
  const reset = v.bool(ctx.body.reset_usage, 'ریست مصرف', { optional: true }) || false;
  const now = Date.now();
  // Extend from expiry if still valid, otherwise from now.
  const expires = addDays ? Math.max(u.expires_at || now, now) + addDays * 86400000 : u.expires_at;
  tx((db) => {
    db.prepare('UPDATE users SET expires_at=?, quota_bytes=quota_bytes+?, updated_at=? WHERE id=?').run(expires, gbToBytes(addGb), now, u.id);
    if (reset) db.prepare('UPDATE user_server_usage SET base_up=up_bytes, base_down=down_bytes WHERE user_id=?').run(u.id);
  });
  audit(`admin:${ctx.admin.username}`, 'user.renew', `user:${u.id}`, { add_days: addDays, add_gb: addGb, reset_usage: reset }, ctx.ip);
  return { user: adminUserView(getUserOr404(u.id)), xui_errors: [] };
});

// Free a user's device slot (lost / reset phone). Their current token stops working.
r.post('/api/admin/users/:id/release-device', requireAdmin, (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const released = sessions.adminRelease(u.id);
  audit(`admin:${ctx.admin.username}`, 'user.release_device', `user:${u.id}`, { released }, ctx.ip);
  return { ok: true, released };
});

r.post('/api/admin/users/:id/repair-configs', requireAdmin, (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const result = zeroConfigRepair.repairUser(u.id, {
    actor: `admin:${ctx.admin.username}`,
    ip: ctx.ip,
  });
  return { ok: result.ok, ...result, user: adminUserView(getUserOr404(u.id)) };
});

r.delete('/api/admin/users/:id', requireAdmin, (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const cfgIds = getDb().prepare('SELECT config_id FROM user_clients WHERE user_id=? AND config_id IS NOT NULL').all(u.id).map((x) => x.config_id);
  tx((db) => {
    db.prepare('DELETE FROM users WHERE id=?').run(u.id);
    for (const cid of cfgIds) db.prepare('DELETE FROM configs WHERE id=?').run(cid); // per-user generated configs
  });
  audit(`admin:${ctx.admin.username}`, 'user.delete', `user:${u.id}`, { username: u.username }, ctx.ip);
  return { ok: true };
});


// ---- groups
r.get('/api/admin/groups', requireAdmin, () => ({
  groups: getDb().prepare('SELECT g.*, (SELECT COUNT(*) FROM users u WHERE u.group_id=g.id) AS user_count FROM groups g ORDER BY g.name').all(),
}));
r.post('/api/admin/groups', requireAdmin, (ctx) => {
  const name = v.str(ctx.body.name, 'نام گروه', { min: 1, max: 64 });
  if (getDb().prepare('SELECT 1 FROM groups WHERE name=?').get(name)) throw new HttpError(409, 'DUPLICATE', 'این گروه وجود دارد');
  const res = getDb().prepare('INSERT INTO groups(name,created_at) VALUES (?,?)').run(name, Date.now());
  audit(`admin:${ctx.admin.username}`, 'group.create', `group:${res.lastInsertRowid}`, { name }, ctx.ip);
  ctx.status = 201;
  return { group: getDb().prepare('SELECT * FROM groups WHERE id=?').get(res.lastInsertRowid) };
});
r.put('/api/admin/groups/:id', requireAdmin, (ctx) => {
  const name = v.str(ctx.body.name, 'نام گروه', { min: 1, max: 64 });
  const res = getDb().prepare('UPDATE groups SET name=? WHERE id=?').run(name, +ctx.params.id);
  if (!res.changes) throw new HttpError(404, 'NOT_FOUND', 'گروه پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'group.update', `group:${ctx.params.id}`, { name }, ctx.ip);
  return { ok: true };
});
r.delete('/api/admin/groups/:id', requireAdmin, (ctx) => {
  const res = getDb().prepare('DELETE FROM groups WHERE id=?').run(+ctx.params.id);
  if (!res.changes) throw new HttpError(404, 'NOT_FOUND', 'گروه پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'group.delete', `group:${ctx.params.id}`, null, ctx.ip);
  return { ok: true };
});

// ---- Free Access administration (standalone pool)
r.get('/api/admin/free-access', requireAdmin, () => {
  const db = getDb();
  const configs = db.prepare(`
    SELECT p.*,
      ((SELECT COUNT(*) FROM free_access_pool_assignments a
        WHERE a.pool_config_id=p.id AND a.expires_at>?)
       + CASE WHEN p.legacy_config_id IS NULL THEN 0 ELSE
         (SELECT COUNT(*) FROM free_access_assignments la
          WHERE la.config_id=p.legacy_config_id AND la.expires_at>?) END
      ) AS assigned_users
    FROM free_access_pool_configs p
    ORDER BY p.created_at DESC,p.id DESC
  `).all(Date.now(), Date.now());
  const users = db.prepare(`
    SELECT * FROM (
      SELECT u.id,u.username,u.status,u.created_at,
        a.pool_config_id AS config_id,a.config_name,a.assigned_at,a.expires_at,'standalone' AS assignment_type
      FROM free_access_pool_assignments a JOIN users u ON u.id=a.user_id
      UNION ALL
      SELECT u.id,u.username,u.status,u.created_at,
        a.config_id,c.name AS config_name,a.assigned_at,a.expires_at,'legacy' AS assignment_type
      FROM free_access_assignments a JOIN users u ON u.id=a.user_id
      JOIN configs c ON c.id=a.config_id
      WHERE NOT EXISTS (SELECT 1 FROM free_access_pool_assignments pa WHERE pa.user_id=a.user_id)
    ) ORDER BY assigned_at DESC LIMIT 500
  `).all();
  return { settings: {
    enabled: settings.get('free_registration_enabled'),
    quota_gb: settings.get('free_access_quota_gb'),
    days: settings.get('free_access_days'),
  }, configs, users };
});

r.put('/api/admin/free-access/settings', requireAdmin, (ctx) => {
  const values = {};
  if (Object.prototype.hasOwnProperty.call(ctx.body, 'enabled')) values.free_registration_enabled = ctx.body.enabled;
  if (Object.prototype.hasOwnProperty.call(ctx.body, 'quota_gb')) values.free_access_quota_gb = ctx.body.quota_gb;
  if (Object.prototype.hasOwnProperty.call(ctx.body, 'days')) values.free_access_days = ctx.body.days;
  try {
    const result = settings.update(values);
    audit(`admin:${ctx.admin.username}`, 'free_access.settings_updated', null, { changed: result.changed }, ctx.ip);
    return { ok: true, settings: {
      enabled: result.settings.free_registration_enabled,
      quota_gb: result.settings.free_access_quota_gb,
      days: result.settings.free_access_days,
    } };
  } catch (e) { throw new HttpError(400, 'VALIDATION', e.message); }
});

r.post('/api/admin/free-access/configs', requireAdmin, (ctx) => {
  const name = v.str(ctx.body.name, 'نام کانفیگ', { min: 1, max: 100 });
  const country = v.str(ctx.body.country, 'کشور', { max: 64, optional: true }) || '';
  const link = v.str(ctx.body.link, 'لینک کانفیگ', { min: 1, max: 32768 });
  const capacity = v.int(ctx.body.capacity, 'ظرفیت', { min: 1, max: 100000 });
  const parsed = validateLinkOr400(link);
  const now = Date.now();
  const result = getDb().prepare(`INSERT INTO free_access_pool_configs
    (name,country,link,protocol,capacity,enabled,created_at,updated_at)
    VALUES (?,?,?,?,?,1,?,?)`).run(name, country, link, parsed.protocol, capacity, now, now);
  const id = Number(result.lastInsertRowid);
  audit(`admin:${ctx.admin.username}`, 'free_access.config_added', `free-pool:${id}`, { capacity, protocol: parsed.protocol }, ctx.ip);
  ctx.status = 201;
  return { ok: true, id };
});

r.put('/api/admin/free-access/configs/:id', requireAdmin, (ctx) => {
  const id = v.int(+ctx.params.id, 'شناسه کانفیگ', { min: 1 });
  const row = getDb().prepare('SELECT * FROM free_access_pool_configs WHERE id=?').get(id);
  if (!row) throw new HttpError(404, 'NOT_FOUND', 'کانفیگ در مخزن رایگان پیدا نشد');
  const name = Object.prototype.hasOwnProperty.call(ctx.body, 'name')
    ? v.str(ctx.body.name, 'نام کانفیگ', { min: 1, max: 100 }) : row.name;
  const country = Object.prototype.hasOwnProperty.call(ctx.body, 'country')
    ? (v.str(ctx.body.country, 'کشور', { max: 64, optional: true }) || '') : row.country;
  const link = Object.prototype.hasOwnProperty.call(ctx.body, 'link')
    ? v.str(ctx.body.link, 'لینک کانفیگ', { min: 1, max: 32768 }) : row.link;
  const parsed = link === row.link ? { protocol: row.protocol } : validateLinkOr400(link);
  const capacity = Object.prototype.hasOwnProperty.call(ctx.body, 'capacity')
    ? v.int(ctx.body.capacity, 'ظرفیت', { min: 1, max: 100000 }) : row.capacity;
  const enabled = Object.prototype.hasOwnProperty.call(ctx.body, 'enabled')
    ? v.bool(ctx.body.enabled, 'وضعیت') : !!row.enabled;
  getDb().prepare(`UPDATE free_access_pool_configs
    SET name=?,country=?,link=?,protocol=?,capacity=?,enabled=?,updated_at=? WHERE id=?`)
    .run(name, country, link, parsed.protocol, capacity, enabled ? 1 : 0, Date.now(), id);
  audit(`admin:${ctx.admin.username}`, 'free_access.config_updated', `free-pool:${id}`, { capacity, enabled }, ctx.ip);
  return { ok: true };
});

r.delete('/api/admin/free-access/configs/:id', requireAdmin, (ctx) => {
  const id = v.int(+ctx.params.id, 'شناسه کانفیگ', { min: 1 });
  const result = getDb().prepare('DELETE FROM free_access_pool_configs WHERE id=?').run(id);
  if (!result.changes) throw new HttpError(404, 'NOT_FOUND', 'کانفیگ در مخزن رایگان پیدا نشد');
  // User assignments deliberately retain their independent link/name snapshots.
  audit(`admin:${ctx.admin.username}`, 'free_access.config_removed', `free-pool:${id}`, null, ctx.ip);
  return { ok: true };
});

r.get('/api/admin/free-access/sources', requireAdmin, () => ({
  sources: getDb().prepare(`SELECT id,name,url,enabled,last_sync_at,last_success_at,last_error,config_count,created_at FROM free_access_sources ORDER BY created_at DESC`).all()
}));
r.post('/api/admin/free-access/sources', requireAdmin, async (ctx) => {
  const name = v.str(ctx.body.name, 'نام اشتراک', { min: 1, max: 100 });
  const url = v.str(ctx.body.url, 'لینک اشتراک', { min: 1, max: 2048 });
  const now = Date.now();
  let parsedUrl; try { parsedUrl = new URL(url); } catch { throw new HttpError(400,'INVALID_SUBSCRIPTION_URL','لینک اشتراک نامعتبر است'); }
  if (!['https:', 'http:'].includes(parsedUrl.protocol) || parsedUrl.username || parsedUrl.password) throw new HttpError(400,'INVALID_SUBSCRIPTION_URL','فقط لینک HTTP یا HTTPS معتبر پذیرفته می‌شود');
  let result;
  try {
    result = getDb().prepare(`INSERT INTO free_access_sources(name,url,created_at,updated_at) VALUES (?,?,?,?)`).run(name,url,now,now);
  } catch (e) { if (String(e.message).includes('UNIQUE')) throw new HttpError(409,'DUPLICATE_SOURCE','این لینک اشتراک قبلاً ثبت شده است'); throw e; }
  const id = Number(result.lastInsertRowid);
  try { const synced = await syncFreeAccessSource(id); audit(`admin:${ctx.admin.username}`,'free_access.source_added',`source:${id}`,{count:synced.count},ctx.ip); return {ok:true,id,count:synced.count}; }
  catch (e) { audit(`admin:${ctx.admin.username}`,'free_access.source_add_failed',`source:${id}`,{error:String(e.message).slice(0,200)},ctx.ip); throw new HttpError(400,'SUBSCRIPTION_SYNC_FAILED',`اشتراک ذخیره شد اما دریافت آن ناموفق بود: ${e.message}`); }
});
r.put('/api/admin/free-access/sources/:id', requireAdmin, async (ctx) => {
  const id = v.int(+ctx.params.id,'شناسه اشتراک',{min:1});
  const row = getDb().prepare('SELECT * FROM free_access_sources WHERE id=?').get(id);
  if (!row) throw new HttpError(404,'NOT_FOUND','اشتراک پیدا نشد');
  const enabled = Object.prototype.hasOwnProperty.call(ctx.body,'enabled') ? v.bool(ctx.body.enabled,'وضعیت') : !!row.enabled;
  const name = Object.prototype.hasOwnProperty.call(ctx.body,'name') ? v.str(ctx.body.name,'نام اشتراک',{min:1,max:100}) : row.name;
  const url = Object.prototype.hasOwnProperty.call(ctx.body,'url') ? v.str(ctx.body.url,'لینک اشتراک',{min:1,max:2048}) : row.url;
  let parsedUrl;
  try { parsedUrl = new URL(url); } catch { throw new HttpError(400,'INVALID_SUBSCRIPTION_URL','لینک اشتراک نامعتبر است'); }
  if (!['https:', 'http:'].includes(parsedUrl.protocol) || parsedUrl.username || parsedUrl.password) throw new HttpError(400,'INVALID_SUBSCRIPTION_URL','فقط لینک HTTP یا HTTPS معتبر پذیرفته می‌شود');
  try {
    getDb().prepare('UPDATE free_access_sources SET name=?,url=?,enabled=?,updated_at=? WHERE id=?').run(name,url,enabled?1:0,Date.now(),id);
  } catch (e) {
    if (String(e.message).includes('UNIQUE')) throw new HttpError(409,'DUPLICATE_SOURCE','این لینک اشتراک قبلاً ثبت شده است');
    throw e;
  }
  if (enabled && (url !== row.url || !row.enabled)) {
    try { await syncFreeAccessSource(id); }
    catch(e) { throw new HttpError(400,'SUBSCRIPTION_SYNC_FAILED',`لینک ذخیره شد اما همگام‌سازی ناموفق بود: ${e.message}`); }
  }
  if (!enabled) getDb().prepare('UPDATE free_access_pool_configs SET enabled=0,updated_at=? WHERE source_id=?').run(Date.now(),id);
  audit(`admin:${ctx.admin.username}`,'free_access.source_updated',`source:${id}`,{enabled,url_changed:url !== row.url},ctx.ip);
  return {ok:true};
});
r.post('/api/admin/free-access/sources/:id/sync', requireAdmin, async (ctx) => {
  const id = v.int(+ctx.params.id,'شناسه اشتراک',{min:1});
  try { const result = await syncFreeAccessSource(id, { force: ctx.body && ctx.body.force === true }); return {ok:true,count:result.count}; }
  catch(e) { throw new HttpError(400,'SUBSCRIPTION_SYNC_FAILED',e.message); }
});
r.delete('/api/admin/free-access/sources/:id', requireAdmin, (ctx) => {
  const id = v.int(+ctx.params.id,'شناسه اشتراک',{min:1});
  const db=getDb(); const row=db.prepare('SELECT id FROM free_access_sources WHERE id=?').get(id);
  if(!row) throw new HttpError(404,'NOT_FOUND','اشتراک پیدا نشد');
  // Keep imported rows and user snapshots; only detach/disable them for new registrations.
  db.prepare('UPDATE free_access_pool_configs SET enabled=0,source_id=NULL,source_key=NULL,updated_at=? WHERE source_id=?').run(Date.now(),id);
  db.prepare('DELETE FROM free_access_sources WHERE id=?').run(id);
  return {ok:true};
});

// ---- configs
r.get('/api/admin/configs', requireAdmin, () => ({ configs: getDb().prepare('SELECT * FROM configs ORDER BY priority, id').all().map(adminConfigView) }));

r.post('/api/admin/configs/validate', requireAdmin, (ctx) => {
  const p = validateLinkOr400(v.str(ctx.body.link, 'لینک', { min: 1, max: 32768 }));
  return { valid: true, ...describeLink(p) };
});

function insertConfig(db, b, parsed, now) {
  const res = db.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,server_id,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,?,?)`).run(b.name || parsed.name || `${parsed.protocol}-${parsed.address}`, b.country || '', b.link, parsed.protocol,
    b.enabled === false ? 0 : 1, b.priority ?? 100, b.scope || 'users', b.server_id ?? null, now, now);
  const id = Number(res.lastInsertRowid);
  setConfigTargets(id, b.user_ids, b.group_ids);
  return id;
}

r.post('/api/admin/configs', requireAdmin, (ctx) => {
  const b = parseConfigBody(ctx.body, false);
  const parsed = validateLinkOr400(b.link);
  checkIdsExist('users', b.user_ids, 'کاربران'); checkIdsExist('groups', b.group_ids, 'گروه‌ها');
  if (b.server_id) checkIdsExist('servers', [b.server_id], 'سرورها');
  const id = tx((db) => insertConfig(db, b, parsed, Date.now()));
  audit(`admin:${ctx.admin.username}`, 'config.create', `config:${id}`, { protocol: parsed.protocol }, ctx.ip);
  ctx.status = 201;
  return { config: adminConfigView(getConfigOr404(id)) };
});

// Paste anything: vless:// vmess:// trojan:// ss:// links and/or https:// subscription URLs (mixed, one per line).
// Manual configs need NO panel API, credentials or token: only the link itself is stored.
r.post('/api/admin/configs/import', requireAdmin, async (ctx) => {
  const text = v.str(ctx.body.text, 'متن کانفیگ', { min: 1, max: 1024 * 512 });
  const save = ctx.body.save === true;
  const d = parseConfigBody({ ...ctx.body, link: 'placeholder-link' }, true);
  checkIdsExist('users', d.user_ids, 'کاربران'); checkIdsExist('groups', d.group_ids, 'گروه‌ها');
  const tokens = text.split(/\s+/).map((t) => t.trim()).filter(Boolean);
  if (tokens.length > 500) throw new HttpError(400, 'VALIDATION', 'حداکثر ۵۰۰ مورد در هر بار');
  const items = [];
  for (const [i, t] of tokens.entries()) {
    if (/^https?:\/\//i.test(t)) {
      let ok = false; let count = 0; let error = null;
      try { const u = new URL(t); ok = !!u.hostname; } catch { error = 'آدرس Subscription نامعتبر است'; }
      if (ok) {
        try {
          const { links, errors } = subs.parseBody(await subs.fetchText(t));
          count = links.length;
          if (!count) { ok = false; error = errors.length ? `هیچ لینک معتبری در Subscription نبود (${errors[0].error})` : 'Subscription خالی است'; }
        } catch (e) { ok = false; error = `دریافت Subscription ناموفق بود: ${e.message}`; }
      }
      items.push({ index: i + 1, kind: 'subscription', input: t, valid: ok, count, error });
    } else {
      try {
        const parsed = parseLink(t);
        items.push({ index: i + 1, kind: 'config', input: t.slice(0, 60), valid: true, details: describeLink(parsed), _link: t, _parsed: parsed });
      } catch (e) {
        items.push({ index: i + 1, kind: 'config', input: t.slice(0, 60), valid: false, error: e instanceof LinkError ? e.message : 'لینک نامعتبر است' });
      }
    }
  }
  const result = { items: items.map(({ _link, _parsed, ...rest }) => rest), saved: { configs: 0, subscriptions: 0 } };
  if (!save) return result;

  const valid = items.filter((x) => x.valid);
  if (!valid.length) throw new HttpError(400, 'INVALID_LINK', 'هیچ مورد معتبری برای ذخیره وجود ندارد', { items: result.items });
  const now = Date.now();
  const singleName = valid.length === 1 ? d.name : undefined;
  tx((db) => {
    valid.filter((x) => x.kind === 'config').forEach((x, k) => {
      insertConfig(db, { ...d, name: singleName, server_id: null, link: x._link, priority: (d.priority ?? 100) + k }, x._parsed, now);
      result.saved.configs++;
    });
  });
  for (const x of valid.filter((y) => y.kind === 'subscription')) {
    const host = (() => { try { return new URL(x.input).hostname; } catch { return 'sub'; } })();
    const res = getDb().prepare(`INSERT INTO subscriptions(name,url,country,priority,scope,user_ids,group_ids,enabled,created_at,updated_at)
      VALUES (?,?,?,?,?,?,?,?,?,?)`).run(singleName || d.country || 'XNET location', x.input, d.country || '', d.priority ?? 100, d.scope || 'users',
      JSON.stringify(d.user_ids || []), JSON.stringify(d.group_ids || []), d.enabled === false ? 0 : 1, now, now);
    await subs.refreshSubscription(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(Number(res.lastInsertRowid)));
    result.saved.subscriptions++;
  }
  audit(`admin:${ctx.admin.username}`, 'config.import', null, result.saved, ctx.ip);
  ctx.status = 201;
  return result;
});

r.post('/api/admin/configs/bulk', requireAdmin, (ctx) => {
  const raw = ctx.body.links;
  const links = (Array.isArray(raw) ? raw : String(raw || '').split(/\r?\n/)).map((s) => String(s).trim()).filter(Boolean);
  if (!links.length) throw new HttpError(400, 'VALIDATION', 'هیچ لینکی وارد نشده است');
  if (links.length > 500) throw new HttpError(400, 'VALIDATION', 'حداکثر ۵۰۰ لینک در هر بار');
  const d = parseConfigBody({ ...ctx.body, link: 'placeholder-link' }, true);
  checkIdsExist('users', d.user_ids, 'کاربران'); checkIdsExist('groups', d.group_ids, 'گروه‌ها');
  const errors = []; const valid = [];
  links.forEach((link, i) => {
    try { valid.push({ link, parsed: parseLink(link) }); } catch (e) { errors.push({ line: i + 1, link: link.slice(0, 60), error: e.message }); }
  });
  const atomic = ctx.body.atomic === true;
  if (atomic && errors.length) throw new HttpError(400, 'INVALID_LINK', 'برخی لینک‌ها نامعتبرند؛ هیچ موردی ثبت نشد', { errors });
  const now = Date.now();
  const ids = tx((db) => valid.map(({ link, parsed }, i) => insertConfig(db, { ...d, name: undefined, link, priority: (d.priority ?? 100) + i }, parsed, now)));
  audit(`admin:${ctx.admin.username}`, 'config.bulk_create', null, { created: ids.length, failed: errors.length }, ctx.ip);
  ctx.status = 201;
  return { created: ids.map((id) => adminConfigView(getConfigOr404(id))), errors };
});

r.put('/api/admin/configs/:id', requireAdmin, (ctx) => {
  const c = getConfigOr404(+ctx.params.id);
  const b = parseConfigBody(ctx.body, true);
  const set = []; const vals = [];
  const put = (col, val) => { set.push(`${col}=?`); vals.push(val); };
  if (b.link !== undefined) { const p = validateLinkOr400(b.link); put('link', b.link); put('protocol', p.protocol); }
  if (b.name !== undefined) put('name', b.name);
  if (b.country !== undefined) put('country', b.country);
  if (b.enabled !== undefined) put('enabled', b.enabled ? 1 : 0);
  if (b.priority !== undefined) put('priority', b.priority);
  if (b.scope !== undefined) put('scope', b.scope);
  if (b.server_id !== undefined) { if (b.server_id) checkIdsExist('servers', [b.server_id], 'سرورها'); put('server_id', b.server_id); }
  checkIdsExist('users', b.user_ids, 'کاربران'); checkIdsExist('groups', b.group_ids, 'گروه‌ها');
  tx((db) => {
    db.prepare(`UPDATE configs SET ${set.concat('updated_at=?').join(',')} WHERE id=?`).run(...vals, Date.now(), c.id);
    setConfigTargets(c.id, b.user_ids, b.group_ids);
  });
  audit(`admin:${ctx.admin.username}`, 'config.update', `config:${c.id}`, { fields: Object.keys(ctx.body) }, ctx.ip);
  return { config: adminConfigView(getConfigOr404(c.id)) };
});

r.delete('/api/admin/configs/:id', requireAdmin, (ctx) => {
  const c = getConfigOr404(+ctx.params.id);
  getDb().prepare('DELETE FROM configs WHERE id=?').run(c.id);
  audit(`admin:${ctx.admin.username}`, 'config.delete', `config:${c.id}`, { name: c.name }, ctx.ip);
  return { ok: true };
});

// ---- Subscription URLs (config source only)
const subView = (x) => ({ id: x.id, name: x.name, url: x.url, country: x.country, priority: x.priority, scope: x.scope,
  user_ids: JSON.parse(x.user_ids || '[]'), group_ids: JSON.parse(x.group_ids || '[]'), enabled: !!x.enabled,
  last_fetch_at: x.last_fetch_at, last_success_at: x.last_success_at || null,
  consecutive_failures: x.consecutive_failures || 0,
  last_error: x.last_error, last_invalid_count: x.last_invalid_count, last_count: x.last_count,
  config_count: getDb().prepare('SELECT COUNT(*) n FROM configs WHERE subscription_id=?').get(x.id).n });
function parseSubBody(b, partial) {
  const opt = { optional: partial };
  const url = v.str(b.url, 'آدرس Subscription', { min: 8, max: 8192, ...opt });
  if (url !== undefined) { try { const u = new URL(url); if (!/^https?:$/.test(u.protocol)) throw 0; } catch { throw new HttpError(400, 'VALIDATION', 'آدرس Subscription باید http یا https باشد'); } }
  const out = {
    name: v.str(b.name, 'نام', { min: 1, max: 100, ...opt }), url,
    country: v.str(b.country, 'کشور', { max: 64, optional: true }),
    priority: v.int(b.priority, 'اولویت', { min: 0, max: 100000, optional: true }),
    scope: v.oneOf(b.scope, 'دامنه تخصیص', ['all', 'groups', 'users'], { optional: true }),
    user_ids: v.ids(b.user_ids, 'کاربران', { optional: true }), group_ids: v.ids(b.group_ids, 'گروه‌ها', { optional: true }),
    enabled: v.bool(b.enabled, 'وضعیت', { optional: true }),
  };
  checkIdsExist('users', out.user_ids, 'کاربران'); checkIdsExist('groups', out.group_ids, 'گروه‌ها');
  return out;
}
r.get('/api/admin/subscriptions', requireAdmin, () => ({ subscriptions: getDb().prepare('SELECT * FROM subscriptions ORDER BY id').all().map(subView) }));
r.post('/api/admin/subscriptions', requireAdmin, async (ctx) => {
  const b = parseSubBody(ctx.body, false); const now = Date.now();
  const res = getDb().prepare(`INSERT INTO subscriptions(name,url,country,priority,scope,user_ids,group_ids,enabled,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,?,?)`).run(b.name, b.url, b.country || '', b.priority ?? 100, b.scope || 'users', JSON.stringify(b.user_ids || []), JSON.stringify(b.group_ids || []), b.enabled === false ? 0 : 1, now, now);
  const id = Number(res.lastInsertRowid);
  audit(`admin:${ctx.admin.username}`, 'subscription.create', `subscription:${id}`, { name: b.name }, ctx.ip);
  const refresh = await subs.refreshSubscription(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(id));
  ctx.status = 201;
  return { subscription: subView(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(id)), refresh };
});
r.put('/api/admin/subscriptions/:id', requireAdmin, async (ctx) => {
  const x = getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(+ctx.params.id);
  if (!x) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  const b = parseSubBody(ctx.body, true);
  const set = []; const vals = []; const put = (c, val) => { set.push(`${c}=?`); vals.push(val); };
  for (const k of ['name', 'url', 'country', 'priority', 'scope']) if (b[k] !== undefined) put(k, b[k]);
  if (b.user_ids !== undefined) put('user_ids', JSON.stringify(b.user_ids));
  if (b.group_ids !== undefined) put('group_ids', JSON.stringify(b.group_ids));
  if (b.enabled !== undefined) { put('enabled', b.enabled ? 1 : 0); getDb().prepare('UPDATE configs SET enabled=? WHERE subscription_id=?').run(b.enabled ? 1 : 0, x.id); }
  getDb().prepare(`UPDATE subscriptions SET ${set.concat('updated_at=?').join(',')} WHERE id=?`).run(...vals, Date.now(), x.id);
  audit(`admin:${ctx.admin.username}`, 'subscription.update', `subscription:${x.id}`, { fields: Object.keys(ctx.body) }, ctx.ip);
  const refresh = await subs.refreshSubscription(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(x.id));
  return { subscription: subView(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(x.id)), refresh };
});
r.post('/api/admin/subscriptions/:id/refresh', requireAdmin, async (ctx) => {
  const x = getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(+ctx.params.id);
  if (!x) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  const refresh = await subs.refreshSubscription(x, undefined, { force: ctx.body && ctx.body.force === true });
  return { subscription: subView(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(x.id)), refresh };
});
r.delete('/api/admin/subscriptions/:id', requireAdmin, (ctx) => {
  const res = tx((db) => { db.prepare('DELETE FROM configs WHERE subscription_id=?').run(+ctx.params.id); return db.prepare('DELETE FROM subscriptions WHERE id=?').run(+ctx.params.id); });
  if (!res.changes) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'subscription.delete', `subscription:${ctx.params.id}`, null, ctx.ip);
  return { ok: true };
});

r.get('/api/admin/audit', requireAdmin, (ctx) => {
  const limit = Math.min(500, Math.max(1, Number(ctx.query.get('limit')) || 100));
  return { logs: getDb().prepare('SELECT * FROM audit_logs ORDER BY id DESC LIMIT ?').all(limit) };
});


// ---- PasarGuard: read-only external usage and explicit user mappings
r.get('/api/admin/pasarguard/status', requireAdmin, () => {
  const db = getDb();
  const cfg = pg.getStoredSettings();
  return {
    configured: !!cfg,
    base_url: cfg ? cfg.base_url : null,
    updated_at: cfg ? cfg.updated_at : null,
    mapping_count: Number(db.prepare(
      'SELECT COUNT(*) AS n FROM pasarguard_mappings'
    ).get().n),
    last_sync_at: db.prepare(
      'SELECT MAX(synced_at) AS t FROM pasarguard_usage'
    ).get().t || null,
    health: providerHealth.getHealth('pasarguard'),
  };
});

r.put('/api/admin/pasarguard/settings', requireAdmin, async (ctx) => {
  const body = ctx.body || {};
  let baseUrl;
  try {
    baseUrl = pg.normalizeBaseUrl(body.base_url);
  } catch {
    throw new HttpError(400, 'VALIDATION', 'آدرس PasarGuard باید HTTPS و فقط شامل دامنه باشد');
  }

  const previous = pg.getStoredSettings();
  let apiKey;
  let encryptedKey;

  if (typeof body.api_key === 'string' && body.api_key.trim()) {
    apiKey = body.api_key.trim();
    if (apiKey.length > 4096) {
      throw new HttpError(400, 'VALIDATION', 'کلید API نامعتبر است');
    }
    encryptedKey = sec.encryptSecret(apiKey);
  } else if (previous) {
    encryptedKey = previous.api_key_enc;
    try {
      apiKey = sec.decryptSecret(encryptedKey);
    } catch {
      throw new HttpError(500, 'PASARGUARD_CONFIG', 'خواندن تنظیمات رمزگذاری‌شده ناموفق بود');
    }
  } else {
    throw new HttpError(400, 'VALIDATION', 'کلید API الزامی است');
  }

  try {
    await pg.testConnection(baseUrl, apiKey);
    providerHealth.recordSuccess('pasarguard');
  } catch (e) {
    providerHealth.recordFailure('pasarguard', e);
    throw new HttpError(502, 'PASARGUARD_CONNECTION', 'اتصال به PasarGuard تأیید نشد؛ تنظیمات ذخیره نشد');
  }

  const now = Date.now();
  getDb().prepare(`
    INSERT INTO pasarguard_settings (id, base_url, api_key_enc, updated_at)
    VALUES (1, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      base_url=excluded.base_url,
      api_key_enc=excluded.api_key_enc,
      updated_at=excluded.updated_at
  `).run(baseUrl, encryptedKey, now);

  audit(ctx.admin.id, 'pasarguard.settings.update', null, {
    base_url: baseUrl,
    tested: true,
  }, ctx.ip);

  return { ok: true, configured: true, base_url: baseUrl, updated_at: now };
});

r.get('/api/admin/pasarguard/users', requireAdmin, async () => {
  const cfg = pg.getStoredSettings();
  if (!cfg) {
    throw new HttpError(400, 'PASARGUARD_CONFIG', 'ابتدا تنظیمات PasarGuard را ثبت کنید');
  }
  try {
    const users = await pg.listSafeUsers(cfg.base_url, sec.decryptSecret(cfg.api_key_enc));
    providerHealth.recordSuccess('pasarguard');
    return { users };
  } catch (e) {
    providerHealth.recordFailure('pasarguard', e);
    throw new HttpError(502, 'PASARGUARD_ERROR', 'دریافت فهرست کاربران PasarGuard ناموفق بود');
  }
});

r.get('/api/admin/pasarguard/mappings', requireAdmin, () => {
  return {
    mappings: getDb().prepare(`
      SELECT m.user_id, u.username, m.pasarguard_user_id,
             x.status AS external_status,
             x.data_limit_bytes, x.used_traffic_bytes,
             x.expire_at, x.synced_at
      FROM pasarguard_mappings m
      JOIN users u ON u.id=m.user_id
      LEFT JOIN pasarguard_usage x
        ON x.user_id=m.user_id
       AND x.pasarguard_user_id=m.pasarguard_user_id
      ORDER BY m.user_id
    `).all(),
  };
});

r.put('/api/admin/pasarguard/mappings/:id', requireAdmin, async (ctx) => {
  const userId = v.int(ctx.params.id, 'شناسه کاربر', { min: 1 });
  getUserOr404(userId);

  const rawId = (ctx.body || {}).pasarguard_user_id;
  if (typeof rawId !== 'string' && typeof rawId !== 'number') {
    throw new HttpError(400, 'VALIDATION', 'شناسه کاربر PasarGuard الزامی است');
  }
  const externalId = String(rawId).trim();
  if (!externalId || externalId.length > 200) {
    throw new HttpError(400, 'VALIDATION', 'شناسه کاربر PasarGuard نامعتبر است');
  }

  const cfg = pg.getStoredSettings();
  if (!cfg) {
    throw new HttpError(400, 'PASARGUARD_CONFIG', 'ابتدا تنظیمات PasarGuard را ثبت کنید');
  }

  let externalUsers;
  try {
    externalUsers = await pg.listSafeUsers(cfg.base_url, sec.decryptSecret(cfg.api_key_enc));
    providerHealth.recordSuccess('pasarguard');
  } catch (e) {
    providerHealth.recordFailure('pasarguard', e);
    throw new HttpError(502, 'PASARGUARD_ERROR', 'بررسی شناسه در PasarGuard ناموفق بود');
  }

  if (!externalUsers.some((u) => String(u.id) === externalId)) {
    throw new HttpError(400, 'VALIDATION', 'این شناسه در فهرست کاربران PasarGuard وجود ندارد');
  }

  const db = getDb();
  const occupied = db.prepare(
    'SELECT user_id FROM pasarguard_mappings WHERE pasarguard_user_id=? AND user_id<>?'
  ).get(externalId, userId);

  if (occupied) {
    throw new HttpError(409, 'MAPPING_EXISTS', 'این حساب PasarGuard قبلاً به کاربر دیگری نگاشت شده است');
  }

  const now = Date.now();
  const existing = db.prepare(
    'SELECT pasarguard_user_id FROM pasarguard_mappings WHERE user_id=?'
  ).get(userId);

  if (existing && String(existing.pasarguard_user_id) !== externalId) {
    db.prepare('DELETE FROM pasarguard_usage WHERE user_id=?').run(userId);
  }

  try {
    db.prepare(`
      INSERT INTO pasarguard_mappings
        (user_id, pasarguard_user_id, created_at, updated_at)
      VALUES (?, ?, ?, ?)
      ON CONFLICT(user_id) DO UPDATE SET
        pasarguard_user_id=excluded.pasarguard_user_id,
        updated_at=excluded.updated_at
    `).run(userId, externalId, now, now);
  } catch {
    throw new HttpError(409, 'MAPPING_EXISTS', 'ذخیره نگاشت انجام نشد؛ احتمالاً این شناسه قبلاً استفاده شده است');
  }

  audit(ctx.admin.id, 'pasarguard.mapping.set', userId, {
    pasarguard_user_id: externalId,
  }, ctx.ip);

  return { ok: true, user_id: userId, pasarguard_user_id: externalId };
});

r.delete('/api/admin/pasarguard/mappings/:id', requireAdmin, (ctx) => {
  const userId = v.int(ctx.params.id, 'شناسه کاربر', { min: 1 });
  const db = getDb();
  const existing = db.prepare(
    'SELECT pasarguard_user_id FROM pasarguard_mappings WHERE user_id=?'
  ).get(userId);

  if (!existing) {
    throw new HttpError(404, 'NOT_FOUND', 'نگاشت PasarGuard برای این کاربر وجود ندارد');
  }

  db.prepare('DELETE FROM pasarguard_usage WHERE user_id=?').run(userId);
  db.prepare('DELETE FROM pasarguard_mappings WHERE user_id=?').run(userId);

  audit(ctx.admin.id, 'pasarguard.mapping.delete', userId, {}, ctx.ip);
  return { ok: true };
});

r.post('/api/admin/pasarguard/sync', requireAdmin, async (ctx) => {
  let result;
  try {
    result = await pg.syncMappedUsage();
    providerHealth.recordSuccess('pasarguard');
  } catch (e) {
    providerHealth.recordFailure('pasarguard', e);
    throw new HttpError(502, 'PASARGUARD_SYNC', 'همگام‌سازی آمار PasarGuard ناموفق بود');
  }

  audit(ctx.admin.id, 'pasarguard.usage.sync', null, {
    synced: result.synced,
    missing: result.missing,
  }, ctx.ip);

  return result;
});



// ---- Guard: independent read-only integration and manual mappings
r.get('/api/admin/guard/status', requireAdmin, () => {
  const db = getDb();
  const cfg = guardPanel.getStoredSettings();
  return {
    configured: !!cfg,
    base_url: cfg ? cfg.base_url : null,
    updated_at: cfg ? cfg.updated_at : null,
    mapping_count: Number(db.prepare('SELECT COUNT(*) AS n FROM guard_mappings').get().n),
    last_sync_at: db.prepare('SELECT MAX(synced_at) AS t FROM guard_usage').get().t || null,
    health: providerHealth.getHealth('guard'),
  };
});

r.put('/api/admin/guard/settings', requireAdmin, async (ctx) => {
  const body = ctx.body || {};
  let baseUrl;
  try {
    baseUrl = guardPanel.normalizeBaseUrl(body.base_url);
  } catch {
    throw new HttpError(400, 'VALIDATION', 'آدرس Guard باید HTTPS و فقط شامل دامنه باشد');
  }

  const previous = guardPanel.getStoredSettings();
  let apiKey;
  let encryptedKey;

  if (typeof body.api_key === 'string' && body.api_key.trim()) {
    apiKey = body.api_key.trim();
    if (apiKey.length > 4096) {
      throw new HttpError(400, 'VALIDATION', 'کلید API نامعتبر است');
    }
    encryptedKey = sec.encryptSecret(apiKey);
  } else if (previous) {
    encryptedKey = previous.api_key_enc;
    try {
      apiKey = sec.decryptSecret(encryptedKey);
    } catch {
      throw new HttpError(500, 'GUARD_CONFIG', 'خواندن تنظیمات رمزگذاری‌شده ناموفق بود');
    }
  } else {
    throw new HttpError(400, 'VALIDATION', 'کلید API الزامی است');
  }

  try {
    await guardPanel.testConnection(baseUrl, apiKey);
    providerHealth.recordSuccess('guard');
  } catch (e) {
    providerHealth.recordFailure('guard', e);
    throw new HttpError(502, 'GUARD_CONNECTION', 'اتصال به Guard تأیید نشد؛ تنظیمات ذخیره نشد');
  }

  const now = Date.now();
  getDb().prepare(`
    INSERT INTO guard_settings (id, base_url, api_key_enc, updated_at)
    VALUES (1, ?, ?, ?)
    ON CONFLICT(id) DO UPDATE SET
      base_url=excluded.base_url,
      api_key_enc=excluded.api_key_enc,
      updated_at=excluded.updated_at
  `).run(baseUrl, encryptedKey, now);

  audit(ctx.admin.id, 'guard.settings.update', null, {
    base_url: baseUrl,
    tested: true,
  }, ctx.ip);

  return { ok: true, configured: true, base_url: baseUrl, updated_at: now };
});

r.get('/api/admin/guard/users', requireAdmin, async () => {
  const cfg = guardPanel.getStoredSettings();
  if (!cfg) throw new HttpError(400, 'GUARD_CONFIG', 'ابتدا تنظیمات Guard را ثبت کنید');

  try {
    const users = await guardPanel.listSubscriptions(cfg.base_url, sec.decryptSecret(cfg.api_key_enc));
    providerHealth.recordSuccess('guard');
    return { users };
  } catch (e) {
    providerHealth.recordFailure('guard', e);
    throw new HttpError(502, 'GUARD_ERROR', 'دریافت فهرست اشتراک‌های Guard ناموفق بود');
  }
});

r.get('/api/admin/guard/mappings', requireAdmin, () => ({
  mappings: getDb().prepare(`
    SELECT m.user_id, u.username, m.guard_subscription_id, m.guard_username,
           x.enabled, x.activated, x.total_usage_raw, x.limit_usage_raw,
           x.limit_expire_raw, x.expired_at, x.last_online_at,
           x.traffic_usage_raw, x.points_json, x.synced_at
    FROM guard_mappings m
    JOIN users u ON u.id=m.user_id
    LEFT JOIN guard_usage x ON x.user_id=m.user_id
    ORDER BY m.user_id
  `).all(),
}));

r.put('/api/admin/guard/mappings/:id', requireAdmin, async (ctx) => {
  const userId = v.int(ctx.params.id, 'شناسه کاربر', { min: 1 });
  getUserOr404(userId);

  const rawId = (ctx.body || {}).guard_subscription_id;
  const externalId = Number(rawId);
  if (
    (typeof rawId !== 'string' && typeof rawId !== 'number') ||
    !Number.isSafeInteger(externalId) || externalId <= 0
  ) {
    throw new HttpError(400, 'VALIDATION', 'شناسه اشتراک Guard نامعتبر است');
  }

  const cfg = guardPanel.getStoredSettings();
  if (!cfg) throw new HttpError(400, 'GUARD_CONFIG', 'ابتدا تنظیمات Guard را ثبت کنید');

  let externalUsers;
  try {
    externalUsers = await guardPanel.listSubscriptions(cfg.base_url, sec.decryptSecret(cfg.api_key_enc));
    providerHealth.recordSuccess('guard');
  } catch (e) {
    providerHealth.recordFailure('guard', e);
    throw new HttpError(502, 'GUARD_ERROR', 'بررسی اشتراک Guard ناموفق بود');
  }

  const external = externalUsers.find((u) => u.id === externalId);
  if (!external) {
    throw new HttpError(400, 'VALIDATION', 'این اشتراک در فهرست Guard وجود ندارد');
  }

  const db = getDb();
  const occupied = db.prepare(
    'SELECT user_id FROM guard_mappings WHERE guard_subscription_id=? AND user_id<>?'
  ).get(externalId, userId);

  if (occupied) {
    throw new HttpError(409, 'MAPPING_EXISTS', 'این اشتراک Guard قبلاً به کاربر دیگری متصل شده است');
  }

  const now = Date.now();
  const existing = db.prepare(
    'SELECT guard_subscription_id FROM guard_mappings WHERE user_id=?'
  ).get(userId);

  if (existing && Number(existing.guard_subscription_id) !== externalId) {
    db.prepare('DELETE FROM guard_usage WHERE user_id=?').run(userId);
  }

  try {
    db.prepare(`
      INSERT INTO guard_mappings
        (user_id, guard_subscription_id, guard_username, created_at, updated_at)
      VALUES (?, ?, ?, ?, ?)
      ON CONFLICT(user_id) DO UPDATE SET
        guard_subscription_id=excluded.guard_subscription_id,
        guard_username=excluded.guard_username,
        updated_at=excluded.updated_at
    `).run(userId, externalId, external.username, now, now);
  } catch {
    throw new HttpError(409, 'MAPPING_EXISTS', 'ذخیره نگاشت Guard انجام نشد');
  }

  audit(ctx.admin.id, 'guard.mapping.set', userId, {
    guard_subscription_id: externalId,
  }, ctx.ip);

  return { ok: true, user_id: userId, guard_subscription_id: externalId };
});

r.delete('/api/admin/guard/mappings/:id', requireAdmin, (ctx) => {
  const userId = v.int(ctx.params.id, 'شناسه کاربر', { min: 1 });
  const db = getDb();
  const existing = db.prepare(
    'SELECT guard_subscription_id FROM guard_mappings WHERE user_id=?'
  ).get(userId);

  if (!existing) {
    throw new HttpError(404, 'NOT_FOUND', 'نگاشت Guard برای این کاربر وجود ندارد');
  }

  db.prepare('DELETE FROM guard_usage WHERE user_id=?').run(userId);
  db.prepare('DELETE FROM guard_mappings WHERE user_id=?').run(userId);

  audit(ctx.admin.id, 'guard.mapping.delete', userId, {}, ctx.ip);
  return { ok: true };
});

r.post('/api/admin/guard/sync', requireAdmin, async (ctx) => {
  const cfg = guardPanel.getStoredSettings();
  if (!cfg) throw new HttpError(400, 'GUARD_CONFIG', 'ابتدا تنظیمات Guard را ثبت کنید');

  let result;
  try {
    result = await guardPanel.syncMappedUsage(cfg.base_url, sec.decryptSecret(cfg.api_key_enc));
    providerHealth.recordSuccess('guard');
  } catch (e) {
    providerHealth.recordFailure('guard', e);
    throw new HttpError(502, 'GUARD_SYNC', 'همگام‌سازی آمار Guard ناموفق بود');
  }

  audit(ctx.admin.id, 'guard.usage.sync', null, result, ctx.ip);
  return result;
});


r.get('/api/v1/announcements', requireUser, (ctx) => {
  const announcements = getDb().prepare(`
    SELECT a.id, a.title, a.body, a.created_at, a.updated_at
    FROM announcements a
    WHERE a.enabled = 1
      AND (
        a.scope = 'all'
        OR EXISTS (
          SELECT 1 FROM announcement_users au
          WHERE au.announcement_id = a.id
            AND au.user_id = ?
        )
      )
    ORDER BY a.updated_at DESC, a.id DESC
  `).all(ctx.user.id);
  return { announcements };
});


function announcementBody(b, partial = false) {
  const opt = { optional: partial };
  return {
    title: v.str(b.title, 'عنوان', { min: 1, max: 160, optional: partial }),
    body: v.str(b.body, 'متن اطلاعیه', { min: 1, max: 5000, optional: partial }),
    scope: v.oneOf(b.scope, 'مخاطبان', ['all', 'users'], { optional: partial }),
    enabled: v.bool(b.enabled, 'وضعیت', { optional: partial }),
    user_ids: v.ids(b.user_ids, 'کاربران', { optional: partial }),
  };
}
function announcementUsersExist(db, ids) {
  if (!ids || !ids.length) return;
  const marks = ids.map(() => '?').join(',');
  const rows = db.prepare(`SELECT id FROM users WHERE id IN (${marks})`).all(...ids);
  if (rows.length !== ids.length) {
    throw new HttpError(400, 'INVALID_USERS', 'یک یا چند شناسه کاربر معتبر نیست');
  }
}
function saveAnnouncementUsers(db, id, scope, ids) {
  db.prepare('DELETE FROM announcement_users WHERE announcement_id=?').run(id);
  if (scope === 'users') {
    if (!ids || !ids.length) {
      throw new HttpError(400, 'USERS_REQUIRED', 'برای اطلاعیه اختصاصی حداقل یک کاربر انتخاب کنید');
    }
    announcementUsersExist(db, ids);
    const ins = db.prepare('INSERT INTO announcement_users(announcement_id,user_id) VALUES (?,?)');
    for (const uid of ids) ins.run(id, uid);
  }
}
r.get('/api/admin/announcements', requireAdmin, () => {
  const db = getDb();
  return {
    announcements: db.prepare(`
      SELECT a.id,a.title,a.body,a.scope,a.enabled,a.created_at,a.updated_at,
        (SELECT json_group_array(user_id) FROM announcement_users WHERE announcement_id=a.id) AS user_ids
      FROM announcements a ORDER BY a.updated_at DESC,a.id DESC
    `).all().map(a => ({ ...a, user_ids: JSON.parse(a.user_ids || '[]') }))
  };
});
r.post('/api/admin/announcements', requireAdmin, (ctx) => {
  const b = announcementBody(ctx.body);
  const scope = b.scope || 'all';
  const enabled = b.enabled === undefined ? true : b.enabled;
  const ids = b.user_ids || [];
  const now = Date.now();
  const id = tx(db => {
    if (scope === 'users' && !ids.length) {
      throw new HttpError(400, 'USERS_REQUIRED', 'برای اطلاعیه اختصاصی حداقل یک کاربر انتخاب کنید');
    }
    announcementUsersExist(db, ids);
    const res = db.prepare(
      'INSERT INTO announcements(title,body,scope,enabled,created_at,updated_at) VALUES (?,?,?,?,?,?)'
    ).run(b.title, b.body, scope, enabled ? 1 : 0, now, now);
    const aid = Number(res.lastInsertRowid);
    saveAnnouncementUsers(db, aid, scope, ids);
    return aid;
  });
  audit(`admin:${ctx.admin.username}`, 'announcement.create', `announcement:${id}`, { scope, enabled }, ctx.ip);
  ctx.status = 201;
  return { ok: true, id };
});
r.put('/api/admin/announcements/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه اطلاعیه', { min: 1 });
  const b = announcementBody(ctx.body, true);
  const db = getDb();
  const old = db.prepare('SELECT * FROM announcements WHERE id=?').get(id);
  if (!old) throw new HttpError(404, 'NOT_FOUND', 'اطلاعیه پیدا نشد');
  const title = b.title ?? old.title;
  const body = b.body ?? old.body;
  const scope = b.scope ?? old.scope;
  const enabled = b.enabled === undefined ? old.enabled : (b.enabled ? 1 : 0);
  const ids = b.user_ids === undefined
    ? db.prepare('SELECT user_id FROM announcement_users WHERE announcement_id=?').all(id).map(x => x.user_id)
    : b.user_ids;
  tx(d => {
    if (scope === 'users' && !ids.length) {
      throw new HttpError(400, 'USERS_REQUIRED', 'برای اطلاعیه اختصاصی حداقل یک کاربر انتخاب کنید');
    }
    announcementUsersExist(d, ids);
    d.prepare('UPDATE announcements SET title=?,body=?,scope=?,enabled=?,updated_at=? WHERE id=?')
      .run(title, body, scope, enabled, Date.now(), id);
    saveAnnouncementUsers(d, id, scope, ids);
  });
  audit(`admin:${ctx.admin.username}`, 'announcement.update', `announcement:${id}`, { scope, enabled }, ctx.ip);
  return { ok: true };
});
r.delete('/api/admin/announcements/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه اطلاعیه', { min: 1 });
  const db = getDb();
  if (!db.prepare('SELECT id FROM announcements WHERE id=?').get(id)) {
    throw new HttpError(404, 'NOT_FOUND', 'اطلاعیه پیدا نشد');
  }
  tx(d => d.prepare('DELETE FROM announcements WHERE id=?').run(id));
  audit(`admin:${ctx.admin.username}`, 'announcement.delete', `announcement:${id}`, {}, ctx.ip);
  return { ok: true };
});


// ------------------------------------------------------------------ VPS monitoring
function monitoringServerView(row, now = Date.now()) {
  const lastSeen = row.last_seen_at || null;
  const online = !!row.enabled && !!lastSeen &&
    (now - lastSeen) <= row.offline_after_seconds * 1000;

  let metrics = null;
  if (row.data_json) {
    try { metrics = JSON.parse(row.data_json); } catch { metrics = null; }
  }

  return {
    id: row.id,
    name: row.name,
    host: row.host,
    category: row.category,
    description: row.description,
    enabled: !!row.enabled,
    cpu_alert: row.cpu_alert,
    ram_alert: row.ram_alert,
    disk_alert: row.disk_alert,
    offline_after_seconds: row.offline_after_seconds,
    created_at: row.created_at,
    updated_at: row.updated_at,
    last_seen_at: lastSeen,
    last_ip: row.last_ip,
    status: !row.enabled ? 'disabled' : online ? 'online' : 'offline',
    metrics,
  };
}

r.post('/api/admin/stats/sync', requireAdmin, async (ctx) => {
  const result = await stats.syncAll(() => {});
  audit(`admin:${ctx.admin.username}`, 'stats.manual_sync', null, result, ctx.ip);
  return result;
});

r.get('/api/admin/monitoring/servers', requireAdmin, () => {
  const rows = getDb().prepare(`
    SELECT s.*, l.collected_at, l.data_json
    FROM monitoring_servers s
    LEFT JOIN monitoring_latest l ON l.server_id=s.id
    ORDER BY s.id DESC
  `).all();
  return { servers: rows.map(monitoringServerView) };
});

r.post('/api/admin/monitoring/servers', requireAdmin, (ctx) => {
  const b = ctx.body;
  const name = v.str(b.name, 'نام سرور', { min: 1, max: 80 });
  const host = v.str(b.host, 'آدرس سرور', { min: 1, max: 255 });
  const category = v.oneOf(b.category || 'other', 'نوع سرور',
    ['vpn', 'website', 'backup', 'test', 'other']);
  const description = v.str(b.description || '', 'توضیحات', { max: 500 });
  const cpuAlert = v.num(b.cpu_alert ?? 90, 'هشدار CPU', { min: 1, max: 100 });
  const ramAlert = v.num(b.ram_alert ?? 90, 'هشدار RAM', { min: 1, max: 100 });
  const diskAlert = v.num(b.disk_alert ?? 90, 'هشدار دیسک', { min: 1, max: 100 });
  const offlineAfter = v.int(b.offline_after_seconds ?? 90, 'مهلت آفلاین', { min: 30, max: 3600 });

  const token = crypto.randomBytes(32).toString('hex');
  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  const now = Date.now();

  const result = tx(d => d.prepare(`
    INSERT INTO monitoring_servers
      (name,host,category,description,token_hash,cpu_alert,ram_alert,disk_alert,
       offline_after_seconds,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,?,?,?)
  `).run(name, host, category, description, tokenHash, cpuAlert, ramAlert,
    diskAlert, offlineAfter, now, now));

  audit(`admin:${ctx.admin.username}`, 'monitoring.server.create',
    `monitoring_server:${result.lastInsertRowid}`, { name, host, category }, ctx.ip);

  return {
    ok: true,
    id: Number(result.lastInsertRowid),
    token,
    message: 'این توکن فقط همین یک‌بار نمایش داده می‌شود؛ آن را ذخیره کنید.',
  };
});

r.get('/api/admin/monitoring/servers/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه سرور', { min: 1 });
  const row = getDb().prepare(`
    SELECT s.*, l.collected_at, l.data_json
    FROM monitoring_servers s
    LEFT JOIN monitoring_latest l ON l.server_id=s.id
    WHERE s.id=?
  `).get(id);
  if (!row) throw new HttpError(404, 'NOT_FOUND', 'سرور مانیتورینگ پیدا نشد');
  return { server: monitoringServerView(row) };
});

r.get('/api/admin/monitoring/servers/:id/history', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه سرور', { min: 1 });
  const range = v.oneOf(ctx.query.get('range') || '24h', 'بازه زمانی',
    ['1h', '24h', '7d']);

  const server = getDb().prepare(
    'SELECT id FROM monitoring_servers WHERE id=?'
  ).get(id);

  if (!server) {
    throw new HttpError(404, 'NOT_FOUND', 'سرور مانیتورینگ پیدا نشد');
  }

  const durations = {
    '1h': 60 * 60 * 1000,
    '24h': 24 * 60 * 60 * 1000,
    '7d': 7 * 24 * 60 * 60 * 1000,
  };

  const since = Date.now() - durations[range];
  const rows = getDb().prepare(`
    SELECT collected_at, data_json
    FROM monitoring_metrics
    WHERE server_id=? AND collected_at>=?
    ORDER BY collected_at ASC
    LIMIT 10000
  `).all(id, since);

  return {
    range,
    metrics: rows.map(row => ({
      collected_at: row.collected_at,
      metrics: JSON.parse(row.data_json),
    })),
  };
});

r.put('/api/admin/monitoring/servers/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه سرور', { min: 1 });
  const b = ctx.body;

  const current = getDb().prepare(
    'SELECT id FROM monitoring_servers WHERE id=?'
  ).get(id);

  if (!current) {
    throw new HttpError(404, 'NOT_FOUND', 'سرور مانیتورینگ پیدا نشد');
  }

  const fields = {
    name: v.str(b.name, 'نام سرور', { min: 1, max: 80, optional: true }),
    host: v.str(b.host, 'آدرس سرور', { min: 1, max: 255, optional: true }),
    category: v.oneOf(b.category, 'نوع سرور',
      ['vpn', 'website', 'backup', 'test', 'other'], { optional: true }),
    description: v.str(b.description, 'توضیحات', { max: 500, optional: true }),
    cpu_alert: v.num(b.cpu_alert, 'هشدار CPU', { min: 1, max: 100, optional: true }),
    ram_alert: v.num(b.ram_alert, 'هشدار RAM', { min: 1, max: 100, optional: true }),
    disk_alert: v.num(b.disk_alert, 'هشدار دیسک', { min: 1, max: 100, optional: true }),
    offline_after_seconds: v.int(b.offline_after_seconds, 'مهلت آفلاین',
      { min: 30, max: 3600, optional: true }),
    enabled: v.bool(b.enabled, 'وضعیت', { optional: true }),
  };

  const columns = [];
  const values = [];

  for (const [key, value] of Object.entries(fields)) {
    if (value !== undefined) {
      columns.push(`${key}=?`);
      values.push(key === 'enabled' ? (value ? 1 : 0) : value);
    }
  }

  if (!columns.length) {
    throw new HttpError(400, 'EMPTY_UPDATE', 'هیچ فیلدی برای ویرایش ارسال نشده است');
  }

  columns.push('updated_at=?');
  values.push(Date.now(), id);

  getDb().prepare(
    `UPDATE monitoring_servers SET ${columns.join(',')} WHERE id=?`
  ).run(...values);

  audit(`admin:${ctx.admin.username}`, 'monitoring.server.update',
    `monitoring_server:${id}`, { fields: Object.keys(b) }, ctx.ip);

  return { ok: true };
});

r.delete('/api/admin/monitoring/servers/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه سرور', { min: 1 });
  const row = getDb().prepare('SELECT id,name FROM monitoring_servers WHERE id=?').get(id);
  if (!row) throw new HttpError(404, 'NOT_FOUND', 'سرور مانیتورینگ پیدا نشد');
  tx(d => d.prepare('DELETE FROM monitoring_servers WHERE id=?').run(id));
  audit(`admin:${ctx.admin.username}`, 'monitoring.server.delete',
    `monitoring_server:${id}`, { name: row.name }, ctx.ip);
  return { ok: true };
});


// Agent endpoint: independent bearer token, no admin session required.
r.post('/api/monitoring/ingest/:id', (ctx) => {
  const id = v.int(ctx.params.id, 'شناسه سرور', { min: 1 });
  const token = bearer(ctx.req);
  if (!token || !/^[a-f0-9]{64}$/i.test(token)) {
    throw new HttpError(401, 'UNAUTHORIZED', 'توکن Agent نامعتبر است');
  }

  const tokenHash = crypto.createHash('sha256').update(token).digest('hex');
  const row = getDb().prepare(
    'SELECT id,token_hash,enabled FROM monitoring_servers WHERE id=?'
  ).get(id);

  const supplied = Buffer.from(tokenHash, 'hex');
  const stored = row ? Buffer.from(row.token_hash, 'hex') : Buffer.alloc(32);
  const valid = row && stored.length === supplied.length &&
    crypto.timingSafeEqual(stored, supplied);

  if (!valid || !row.enabled) {
    throw new HttpError(401, 'UNAUTHORIZED', 'دسترسی Agent تأیید نشد');
  }

  const b = ctx.body;
  const numeric = (value, name, min = 0, max = Number.MAX_SAFE_INTEGER) => {
    const n = Number(value);
    if (!Number.isFinite(n) || n < min || n > max) {
      throw new HttpError(400, 'VALIDATION', `${name} نامعتبر است`);
    }
    return n;
  };

  const metrics = {
    cpu_percent: numeric(b.cpu_percent, 'CPU', 0, 100),
    memory: {
      total_bytes: numeric(b.memory?.total_bytes, 'RAM کل'),
      used_bytes: numeric(b.memory?.used_bytes, 'RAM مصرفی'),
      percent: numeric(b.memory?.percent, 'درصد RAM', 0, 100),
    },
    swap: {
      total_bytes: numeric(b.swap?.total_bytes ?? 0, 'Swap کل'),
      used_bytes: numeric(b.swap?.used_bytes ?? 0, 'Swap مصرفی'),
      percent: numeric(b.swap?.percent ?? 0, 'درصد Swap', 0, 100),
    },
    disks: Array.isArray(b.disks) ? b.disks.slice(0, 30).map((d) => ({
      mount: v.str(d.mount, 'مسیر دیسک', { min: 1, max: 128 }),
      total_bytes: numeric(d.total_bytes, 'حجم کل دیسک'),
      used_bytes: numeric(d.used_bytes, 'حجم مصرفی دیسک'),
      percent: numeric(d.percent, 'درصد دیسک', 0, 100),
    })) : [],
    network: {
      rx_bytes: numeric(b.network?.rx_bytes ?? 0, 'دریافت شبکه'),
      tx_bytes: numeric(b.network?.tx_bytes ?? 0, 'ارسال شبکه'),
      rx_bps: numeric(b.network?.rx_bps ?? 0, 'سرعت دریافت'),
      tx_bps: numeric(b.network?.tx_bps ?? 0, 'سرعت ارسال'),
    },
    uptime_seconds: numeric(b.uptime_seconds ?? 0, 'مدت روشن بودن'),
    load: Array.isArray(b.load) ? b.load.slice(0, 3).map((x) => numeric(x, 'Load', 0, 100000)) : [],
    temperatures: Array.isArray(b.temperatures)
      ? b.temperatures.slice(0, 20).map((x) => numeric(x, 'دما', -100, 250))
      : [],
  };

  const now = Date.now();
  const json = JSON.stringify(metrics);
  tx(d => {
    d.prepare(`
      UPDATE monitoring_servers
      SET last_seen_at=?, last_ip=?, updated_at=?
      WHERE id=?
    `).run(now, ctx.ip, now, id);

    d.prepare(`
      INSERT INTO monitoring_latest(server_id,collected_at,data_json)
      VALUES (?,?,?)
      ON CONFLICT(server_id) DO UPDATE SET
        collected_at=excluded.collected_at,
        data_json=excluded.data_json
    `).run(id, now, json);

    const latestHistory = d.prepare(
      'SELECT MAX(collected_at) AS t FROM monitoring_metrics WHERE server_id=?'
    ).get(id).t;

    if (!latestHistory || now - latestHistory >= 60000) {
      d.prepare(`
        INSERT OR IGNORE INTO monitoring_metrics(server_id,collected_at,data_json)
        VALUES (?,?,?)
      `).run(id, now, json);

      d.prepare(
        'DELETE FROM monitoring_metrics WHERE server_id=? AND collected_at<?'
      ).run(id, now - 30 * 24 * 60 * 60 * 1000);
    }
  });

  return { ok: true, received_at: now };
});

module.exports = { router: r, limiter };
