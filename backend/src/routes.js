'use strict';
const { getDb, tx } = require('./db');
const { config } = require('./config');
const { Router, HttpError, v, USERNAME_RE, parseCookies } = require('./http');
const sec = require('./security');
const { parseLink, describeLink, LinkError } = require('./links');
const { GB, getUsage, subscriptionStatus, accountView, allowedConfigs, audit, STATUS_MESSAGES } = require('./services');
const stats = require('./stats');
const pg = require('./pasarguard');
const guardPanel = require('./guard');
const subs = require('./subscriptions');
const userSubs = require('./user-subscription-refresh');
const crypto = require('node:crypto');
const sessions = require('./sessions');
const settings = require('./settings');

const limiter = new sec.LoginLimiter(settings.get('login_max_attempts'), settings.get('login_window_minutes') * 60000);
setInterval(() => limiter.sweep(), 60000).unref();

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
function refreshFreeAssignment(userId) {
  const db = getDb();
  const current = db.prepare(`
    SELECT a.config_id,c.enabled AS config_enabled,f.enabled AS pool_enabled
    FROM free_access_assignments a
    JOIN configs c ON c.id=a.config_id
    JOIN free_access_configs f ON f.config_id=a.config_id
    WHERE a.user_id=?
  `).get(userId);
  if (!current || (current.config_enabled && current.pool_enabled)) return;
  tx((d) => {
    const replacement = d.prepare(`
      SELECT f.config_id FROM free_access_configs f
      JOIN configs c ON c.id=f.config_id
      WHERE f.enabled=1 AND c.enabled=1 AND f.config_id<>?
        AND (SELECT COUNT(*) FROM free_access_assignments a JOIN users u ON u.id=a.user_id WHERE a.config_id=f.config_id AND u.status='active' AND (u.expires_at IS NULL OR u.expires_at> ?)) < f.capacity
      ORDER BY RANDOM() LIMIT 1
    `).get(current.config_id, Date.now());
    if (!replacement) return;
    d.prepare('DELETE FROM config_users WHERE user_id=? AND config_id=?').run(userId, current.config_id);
    d.prepare('INSERT OR IGNORE INTO config_users(config_id,user_id) VALUES (?,?)').run(replacement.config_id, userId);
    d.prepare('UPDATE free_access_assignments SET config_id=?,assigned_at=? WHERE user_id=?')
      .run(replacement.config_id, Date.now(), userId);
  });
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
  const acc = accountView(u);
  const configIds = getDb().prepare('SELECT config_id FROM config_users WHERE user_id=?').all(u.id).map((r) => r.config_id);
  return {
    ...acc, user_status: u.status, xui_email: u.xui_email, group_id: u.group_id, note: u.note,
    device_session_active: sessions.status(u.id, u.token_version).active,
    device_session_expires_at: sessions.status(u.id, u.token_version).expires_at,
    config_ids: configIds, allowed_config_count: allowedConfigs(u).length,
    free_access: getDb().prepare('SELECT config_id,assigned_at FROM free_access_assignments WHERE user_id=?').get(u.id) || null,
    online: (acc.rate_up_bps + acc.rate_down_bps) > 0,
    xui_clients: [], provision_error: null, // compatibility fields only; no external XUI calls
    subscriptions: getDb().prepare("SELECT id,name,url,enabled,last_error,last_count FROM subscriptions WHERE scope='users' AND user_ids LIKE ?").all(`%${u.id}%`),
    last_login_at: u.last_login_at, last_seen_at: u.last_seen_at, created_at: u.created_at, updated_at: u.updated_at,
  };
}

function adminConfigView(c) {
  const db = getDb();
  let host = '';
  try { const p = parseLink(c.link); host = `${p.address}:${p.port}`; } catch { /* stored links are validated */ }
  return {
    id: c.id, name: c.name, country: c.country, link: c.link, protocol: c.protocol, endpoint: host,
    enabled: !!c.enabled, priority: c.priority, scope: c.scope, subscription_id: c.subscription_id || null, source: c.source || 'manual',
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
function parseConfigBody(b, partial) {
  const opt = { optional: partial };
  return {
    name: v.str(b.name, 'نام', { max: 100, optional: true }),
    country: v.str(b.country, 'کشور', { max: 64, optional: true }),
    enabled: v.bool(b.enabled, 'وضعیت', { optional: true }),
    priority: v.int(b.priority, 'اولویت', { min: 0, max: 100000, optional: true }),
    scope: v.oneOf(b.scope, 'دامنه تخصیص', ['all', 'groups', 'users'], { optional: true }),
    user_ids: v.ids(b.user_ids, 'کاربران', { optional: true }),
    group_ids: v.ids(b.group_ids, 'گروه‌ها', { optional: true }),
    link: partial ? (b.link === undefined ? undefined : v.str(b.link, 'لینک', { min: 10, max: 8192 })) : v.str(b.link, 'لینک', { min: 10, max: 8192 }),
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

// ---------------------------------------------------------------- app API
r.post('/api/v1/auth/register', (ctx) => {
  if (!settings.get('free_registration_enabled')) throw new HttpError(403, 'REGISTRATION_DISABLED', 'ثبت‌نام رایگان در حال حاضر فعال نیست');
  const username = v.str(ctx.body.username, 'نام کاربری', { min: 3, max: 32, re: USERNAME_RE });
  const password = v.str(ctx.body.password, 'رمز عبور', { min: 8, max: 128 });
  const keys = loginGuard(ctx, 'register', username);
  if (getDb().prepare('SELECT 1 FROM users WHERE username=?').get(username)) {
    limiter.fail(keys);
    throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
  }
  const now = Date.now();
  let userId;
  try {
    userId = tx((db) => {
      const pool = db.prepare(`
        SELECT f.config_id FROM free_access_configs f
        JOIN configs c ON c.id=f.config_id
        WHERE f.enabled=1 AND c.enabled=1
          AND (SELECT COUNT(*) FROM free_access_assignments a JOIN users u ON u.id=a.user_id WHERE a.config_id=f.config_id AND u.status='active' AND (u.expires_at IS NULL OR u.expires_at> ?)) < f.capacity
        ORDER BY RANDOM() LIMIT 1
      `).get(now);
      if (!pool) throw new HttpError(503, 'FREE_ACCESS_UNAVAILABLE', 'ظرفیت دسترسی رایگان تکمیل شده است؛ لطفاً بعداً تلاش کنید');
      const quota = Math.round(settings.get('free_access_quota_gb') * GB);
      const days = settings.get('free_access_days');
      const expires = days > 0 ? now + days * 86400000 : null;
      const created = db.prepare(`
        INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,note,created_at,updated_at)
        VALUES (?,?,'active',?,?,'ثبت‌نام خودکار · Free Access',?,?)
      `).run(username, sec.hashPassword(password), quota, expires, now, now);
      const id = Number(created.lastInsertRowid);
      db.prepare('INSERT INTO config_users(config_id,user_id) VALUES (?,?)').run(pool.config_id, id);
      db.prepare('INSERT INTO free_access_assignments(user_id,config_id,assigned_at) VALUES (?,?,?)').run(id, pool.config_id, now);
      return id;
    });
  } catch (e) {
    if (e.code === 'SQLITE_CONSTRAINT_UNIQUE') throw new HttpError(409, 'DUPLICATE', 'این نام کاربری قبلاً ثبت شده است');
    throw e;
  }
  limiter.fail(keys); // cap successful registrations per IP/username within the configured window
  const user = getUserOr404(userId);
  const issued = sessions.claim(user.id,
    (sid, tv) => sec.signToken({ sub: user.id, role: 'user', tv, sid }, settings.get('user_token_ttl_hours')),
    { ip: ctx.ip, userAgent: ctx.req.headers['user-agent'] });
  if (!issued) throw new HttpError(409, 'ALREADY_ACTIVE', 'ورود خودکار انجام نشد؛ لطفاً با حساب ساخته‌شده وارد شوید');
  getDb().prepare('UPDATE users SET last_login_at=?, last_seen_at=? WHERE id=?').run(now, now, user.id);
  audit(`user:${user.username}`, 'user.register', `user:${user.id}`, { free_access: true }, ctx.ip);
  return { token: issued.token, expires_at: issued.exp, account: accountView(user) };
});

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

// Published announcements are read-only for app users and never affect VPN access.
r.get('/api/v1/announcements', requireUser, () => {
  const now = Date.now();
  const announcements = getDb().prepare(`
    SELECT id, title, body, kind, created_at, updated_at
    FROM announcements
    WHERE enabled=1 AND (starts_at IS NULL OR starts_at<=?) AND (ends_at IS NULL OR ends_at>?)
    ORDER BY CASE kind WHEN 'urgent' THEN 0 WHEN 'update' THEN 1 WHEN 'offer' THEN 2 ELSE 3 END,
      created_at DESC, id DESC
    LIMIT 10
  `).all(now, now);
  return { announcements };
});
// No user/subscription id or URL from the client; ownership is resolved server-side.
r.post('/api/v1/subscriptions/refresh', requireUser, async (ctx) => {
  await userSubs.refreshUser(ctx.user.id, () => requireUser(ctx));
  return { ok: true };
});


r.get('/api/v1/usage', requireUser, (ctx) => {
  const a = accountView(ctx.user);
  return { used_bytes: a.used_bytes, upload_bytes: a.upload_bytes, download_bytes: a.download_bytes, quota_bytes: a.quota_bytes, remaining_bytes: a.remaining_bytes, synced_at: a.usage_synced_at };
});

r.get('/api/v1/configs', requireUser, (ctx) => {
  refreshFreeAssignment(ctx.user.id);
  const account = accountView(ctx.user);
  if (account.status !== 'ACTIVE') throw new HttpError(403, account.status, account.status_message, { account });
  const list = allowedConfigs(ctx.user).map((c) => {
    const p = parseLink(c.link);
    return { id: c.id, name: c.name, country: c.country, protocol: c.protocol, priority: c.priority, outbound: p.outbound, updated_at: c.updated_at };
  });
  if (!list.length) throw new HttpError(404, 'NO_CONFIG', STATUS_MESSAGES.NO_CONFIG, { account });
  const version = list.map((c) => `${c.id}:${c.updated_at}`).join(',');
  return { account, configs: list, version: require('node:crypto').createHash('sha1').update(version).digest('hex'), sync_after_seconds: CONFIG_SYNC_SECONDS, subscription_usage: userSubs.usageFor(ctx.user.id), support_telegram: settings.get('support_telegram') };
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

// ---- announcements
const announcementView = (x) => ({
  id: x.id, title: x.title, body: x.body, kind: x.kind,
  enabled: !!x.enabled, starts_at: x.starts_at, ends_at: x.ends_at,
  created_at: x.created_at, updated_at: x.updated_at,
});
function parseAnnouncementBody(b, partial) {
  const opt = { optional: partial };
  const startsAt = b.starts_at === null ? null : v.int(b.starts_at, 'زمان انتشار', { min: 0, optional: true });
  const endsAt = b.ends_at === null ? null : v.int(b.ends_at, 'زمان انقضا', { min: 0, optional: true });
  if (startsAt != null && endsAt != null && endsAt <= startsAt) {
    throw new HttpError(400, 'VALIDATION', 'زمان انقضا باید بعد از زمان انتشار باشد');
  }
  return {
    title: v.str(b.title, 'عنوان', { min: 1, max: 100, ...opt }),
    body: v.str(b.body, 'متن اطلاعیه', { min: 1, max: 4000, ...opt }),
    kind: v.oneOf(b.kind, 'نوع اطلاعیه', ['info', 'update', 'offer', 'urgent'], { optional: partial }),
    enabled: v.bool(b.enabled, 'وضعیت انتشار', { optional: partial }),
    starts_at: startsAt,
    ends_at: endsAt,
  };
}
r.get('/api/admin/announcements', requireAdmin, () => ({
  announcements: getDb().prepare('SELECT * FROM announcements ORDER BY created_at DESC, id DESC').all().map(announcementView),
}));
r.post('/api/admin/announcements', requireAdmin, (ctx) => {
  const b = parseAnnouncementBody(ctx.body, false);
  const now = Date.now();
  const result = getDb().prepare(`
    INSERT INTO announcements(title,body,kind,enabled,starts_at,ends_at,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?)
  `).run(b.title, b.body, b.kind || 'info', b.enabled === false ? 0 : 1, b.starts_at ?? null, b.ends_at ?? null, now, now);
  const id = Number(result.lastInsertRowid);
  audit(`admin:${ctx.admin.username}`, 'announcement.create', `announcement:${id}`, { kind: b.kind || 'info' }, ctx.ip);
  ctx.status = 201;
  return { announcement: announcementView(getDb().prepare('SELECT * FROM announcements WHERE id=?').get(id)) };
});
r.put('/api/admin/announcements/:id', requireAdmin, (ctx) => {
  const current = getDb().prepare('SELECT * FROM announcements WHERE id=?').get(+ctx.params.id);
  if (!current) throw new HttpError(404, 'NOT_FOUND', 'اطلاعیه پیدا نشد');
  const b = parseAnnouncementBody(ctx.body, true);
  const nextStarts = Object.prototype.hasOwnProperty.call(ctx.body, 'starts_at') ? b.starts_at : current.starts_at;
  const nextEnds = Object.prototype.hasOwnProperty.call(ctx.body, 'ends_at') ? b.ends_at : current.ends_at;
  if (nextStarts != null && nextEnds != null && nextEnds <= nextStarts) {
    throw new HttpError(400, 'VALIDATION', 'زمان انقضا باید بعد از زمان انتشار باشد');
  }
  const values = [];
  const fields = [];
  for (const key of ['title', 'body', 'kind', 'enabled', 'starts_at', 'ends_at']) {
    if (Object.prototype.hasOwnProperty.call(ctx.body, key)) {
      fields.push(`${key}=?`);
      const value = b[key];
      values.push(key === 'enabled' ? (value ? 1 : 0) : value);
    }
  }
  if (fields.length) getDb().prepare(`UPDATE announcements SET ${fields.concat('updated_at=?').join(',')} WHERE id=?`).run(...values, Date.now(), current.id);
  const updated = getDb().prepare('SELECT * FROM announcements WHERE id=?').get(current.id);
  audit(`admin:${ctx.admin.username}`, 'announcement.update', `announcement:${current.id}`, { fields: Object.keys(ctx.body) }, ctx.ip);
  return { announcement: announcementView(updated) };
});
r.delete('/api/admin/announcements/:id', requireAdmin, (ctx) => {
  const current = getDb().prepare('SELECT * FROM announcements WHERE id=?').get(+ctx.params.id);
  if (!current) throw new HttpError(404, 'NOT_FOUND', 'اطلاعیه پیدا نشد');
  getDb().prepare('DELETE FROM announcements WHERE id=?').run(current.id);
  audit(`admin:${ctx.admin.username}`, 'announcement.delete', `announcement:${current.id}`, { title: current.title }, ctx.ip);
  return { ok: true };
});
// ---- free access pool: only existing, validated XNET config records can be allocated.
r.get('/api/admin/free-access', requireAdmin, () => {
  const db = getDb();
  const rows = db.prepare(`
    SELECT f.config_id,f.capacity,f.enabled,f.created_at,f.updated_at,c.name,c.country,c.protocol,c.enabled AS config_enabled,
      (SELECT COUNT(*) FROM free_access_assignments a WHERE a.config_id=f.config_id) AS assigned,
      (SELECT COUNT(*) FROM free_access_assignments a JOIN users u ON u.id=a.user_id WHERE a.config_id=f.config_id AND u.status='active' AND (u.expires_at IS NULL OR u.expires_at> ?)) AS active_assigned
    FROM free_access_configs f JOIN configs c ON c.id=f.config_id ORDER BY f.created_at DESC
  `).all(Date.now());
  return { enabled: settings.get('free_registration_enabled'), quota_gb: settings.get('free_access_quota_gb'),
    days: settings.get('free_access_days'), configs: rows };
});
r.post('/api/admin/free-access/configs', requireAdmin, (ctx) => {
  const configId = v.int(ctx.body.config_id, 'کانفیگ', { min: 1 });
  const capacity = v.int(ctx.body.capacity, 'ظرفیت', { min: 1, max: 1000000 });
  const configRow = getConfigOr404(configId);
  if (configRow.source !== 'manual' || configRow.subscription_id != null) throw new HttpError(400, 'FREE_ACCESS_CONFIG_SOURCE', 'برای مخزن رایگان فقط کانفیگ دستی قابل تخصیص است؛ کانفیگ Subscription را مستقیماً انتخاب نکنید');
  if (configRow.scope !== 'users') throw new HttpError(400, 'FREE_ACCESS_CONFIG_SCOPE', 'دامنه کانفیگ باید «کاربران خاص» باشد');
  const now = Date.now();
  getDb().prepare(`INSERT INTO free_access_configs(config_id,capacity,enabled,created_at,updated_at)
    VALUES (?,?,1,?,?) ON CONFLICT(config_id) DO UPDATE SET capacity=excluded.capacity,enabled=1,updated_at=excluded.updated_at`)
    .run(configId, capacity, now, now);
  audit(`admin:${ctx.admin.username}`, 'free_access.config_add', `config:${configId}`, { capacity }, ctx.ip);
  return { ok: true, config_id: configId, name: configRow.name };
});
r.put('/api/admin/free-access/configs/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'کانفیگ', { min: 1 });
  const current = getDb().prepare('SELECT * FROM free_access_configs WHERE config_id=?').get(id);
  if (!current) throw new HttpError(404, 'NOT_FOUND', 'این کانفیگ در مخزن رایگان نیست');
  const capacity = ctx.body.capacity === undefined ? current.capacity : v.int(ctx.body.capacity, 'ظرفیت', { min: 1, max: 1000000 });
  const enabled = ctx.body.enabled === undefined ? !!current.enabled : v.bool(ctx.body.enabled, 'وضعیت');
  const assigned = Number(getDb().prepare("SELECT COUNT(*) n FROM free_access_assignments a JOIN users u ON u.id=a.user_id WHERE a.config_id=? AND u.status='active' AND (u.expires_at IS NULL OR u.expires_at>?)").get(id, Date.now()).n);
  if (capacity < assigned) throw new HttpError(409, 'CAPACITY_IN_USE', 'ظرفیت نمی‌تواند از تعداد کاربران تخصیص‌یافته کمتر باشد');
  getDb().prepare('UPDATE free_access_configs SET capacity=?,enabled=?,updated_at=? WHERE config_id=?').run(capacity, enabled ? 1 : 0, Date.now(), id);
  audit(`admin:${ctx.admin.username}`, 'free_access.config_update', `config:${id}`, { capacity, enabled }, ctx.ip);
  return { ok: true };
});
r.delete('/api/admin/free-access/configs/:id', requireAdmin, (ctx) => {
  const id = v.int(ctx.params.id, 'کانفیگ', { min: 1 });
  const assigned = Number(getDb().prepare('SELECT COUNT(*) n FROM free_access_assignments WHERE config_id=?').get(id).n);
  if (assigned) throw new HttpError(409, 'CONFIG_ASSIGNED', 'این کانفیگ به کاربران تخصیص داده شده است؛ ابتدا آن را غیرفعال کنید');
  const result = getDb().prepare('DELETE FROM free_access_configs WHERE config_id=?').run(id);
  if (!result.changes) throw new HttpError(404, 'NOT_FOUND', 'کانفیگ پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'free_access.config_remove', `config:${id}`, null, ctx.ip);
  return { ok: true };
});

r.get('/api/admin/settings', requireAdmin, () => ({
  settings: settings.getAll(),
}));

r.put('/api/admin/settings', requireAdmin, (ctx) => {
  const allowed = [
    'user_token_ttl_hours',
    'admin_token_ttl_hours',
    'login_max_attempts',
    'login_window_minutes',
    'stats_interval_seconds',
    'subscription_refresh_minutes',
    'enforce_on_xui',
    'xui_allow_insecure_tls',
    'public_url',
    'default_quota_gb',
    'default_subscription_days',
    'sync_enabled',
    'support_telegram',
    'free_registration_enabled',
    'free_access_quota_gb',
    'free_access_days',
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
  const users = db.prepare('SELECT * FROM users').all();
  const counts = { total: users.length, ACTIVE: 0, BLOCKED: 0, EXPIRED: 0, QUOTA_EXCEEDED: 0, online: 0, connected_24h: 0 };
  let traffic = 0; const now = Date.now();
  for (const u of users) {
    const usage = getUsage(u.id); traffic += usage.used;
    counts[subscriptionStatus(u, usage)]++;
    if (u.last_seen_at && now - u.last_seen_at < 10 * 60000) counts.online++;
    if (u.last_connect_at && now - u.last_connect_at < 86400000) counts.connected_24h++;
  }
  const cfg = db.prepare('SELECT COUNT(*) total, SUM(enabled) enabled FROM configs').get();
  const servers = []; // no 3X-UI operational dependency
  return { users: counts, total_traffic_bytes: traffic, configs: { total: cfg.total, enabled: cfg.enabled || 0 }, servers };
});

// ---- users
r.get('/api/admin/users', requireAdmin, (ctx) => {
  const q = (ctx.query.get('q') || '').trim();
  const rows = q
    ? getDb().prepare("SELECT * FROM users WHERE username LIKE ? ESCAPE '\\' OR note LIKE ? ESCAPE '\\' ORDER BY id DESC").all(...Array(2).fill(`%${q.replace(/[%_\\]/g, '\\$&')}%`))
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
function userAssignConfigs(userId, configIds) {
  const db = getDb();
  if (configIds.length) {
    const rows = db.prepare(`SELECT id,source,subscription_id FROM configs WHERE id IN (${configIds.map(() => '?').join(',')})`).all(...configIds);
    if (rows.some((row) => row.source !== 'manual' || row.subscription_id != null)) {
      throw new HttpError(400, 'DERIVED_CONFIG_READ_ONLY', 'کانفیگ‌های مشتق‌شده از Subscription مستقیماً قابل تخصیص نیستند؛ دامنه تخصیص را از خود Subscription مدیریت کنید.');
    }
  }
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
    const res = db.prepare(`INSERT INTO users(username,password_hash,status,quota_bytes,expires_at,xui_email,group_id,note,created_at,updated_at)
      VALUES (?,?,?,?,?,?,?,?,?,?)`).run(b.username, sec.hashPassword(b.password), b.status || 'active', gbToBytes(quotaGb), expires, null, b.group_id ?? null, b.note || '', now, now);
    const uid = Number(res.lastInsertRowid);
    if (b.config_ids) userAssignConfigs(uid, b.config_ids);
    return uid;
  });
  audit(`admin:${ctx.admin.username}`, 'user.create', `user:${id}`, { username: b.username }, ctx.ip);
  ctx.status = 201;
  return { user: adminUserView(getUserOr404(id)), provision: { created: [], errors: [], skipped: true } };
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
  return { user: adminUserView(getUserOr404(u.id)), xui_errors: [] };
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

r.delete('/api/admin/users/:id', requireAdmin, async (ctx) => {
  const u = getUserOr404(+ctx.params.id);
  const legacyConfigIds = getDb().prepare("SELECT config_id FROM user_clients WHERE user_id=? AND config_id IS NOT NULL").all(u.id).map((x) => x.config_id);
  tx((db) => {
    db.prepare('DELETE FROM users WHERE id=?').run(u.id);
    for (const cid of legacyConfigIds) db.prepare("DELETE FROM configs WHERE id=? AND source='xui'").run(cid);
  });
  audit(`admin:${ctx.admin.username}`, 'user.delete', `user:${u.id}`, { username: u.username, legacy_configs_removed: legacyConfigIds.length }, ctx.ip);
  return { ok: true, xui_errors: [] };
});

r.post('/api/admin/users/:id/provision', requireAdmin, () => {
  throw new HttpError(410, 'PROVISIONING_DISABLED', 'ساخت خودکار 3X-UI غیرفعال است؛ کانفیگ‌ها از Subscription دریافت می‌شوند.');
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

// ---- configs
r.get('/api/admin/configs', requireAdmin, () => ({ configs: getDb().prepare('SELECT * FROM configs ORDER BY priority, id').all().map(adminConfigView) }));

r.post('/api/admin/configs/validate', requireAdmin, (ctx) => {
  const p = validateLinkOr400(v.str(ctx.body.link, 'لینک', { min: 1, max: 8192 }));
  return { valid: true, ...describeLink(p) };
});

function insertConfig(db, b, parsed, now) {
  const res = db.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,server_id,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,?,?)`).run(b.name || parsed.name || `${parsed.protocol}-${parsed.address}`, b.country || '', b.link, parsed.protocol,
    b.enabled === false ? 0 : 1, b.priority ?? 100, b.scope || 'users', null, now, now);
  const id = Number(res.lastInsertRowid);
  setConfigTargets(id, b.user_ids, b.group_ids);
  return id;
}

r.post('/api/admin/configs', requireAdmin, (ctx) => {
  const b = parseConfigBody(ctx.body, false);
  const parsed = validateLinkOr400(b.link);
  checkIdsExist('users', b.user_ids, 'کاربران'); checkIdsExist('groups', b.group_ids, 'گروه‌ها');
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
      VALUES (?,?,?,?,?,?,?,?,?,?)`).run(singleName || `Subscription ${host}`, x.input, d.country || '', d.priority ?? 100, d.scope || 'users',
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
  if (c.source === 'subscription' || c.subscription_id != null) throw new HttpError(409, 'DERIVED_CONFIG_READ_ONLY', 'این کانفیگ از Subscription ساخته شده است؛ فقط خود Subscription قابل ویرایش است.');
  const b = parseConfigBody(ctx.body, true);
  const set = []; const vals = [];
  const put = (col, val) => { set.push(`${col}=?`); vals.push(val); };
  if (b.link !== undefined) { const p = validateLinkOr400(b.link); put('link', b.link); put('protocol', p.protocol); }
  if (b.name !== undefined) put('name', b.name);
  if (b.country !== undefined) put('country', b.country);
  if (b.enabled !== undefined) put('enabled', b.enabled ? 1 : 0);
  if (b.priority !== undefined) put('priority', b.priority);
  if (b.scope !== undefined) put('scope', b.scope);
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
  if (c.source === 'subscription' || c.subscription_id != null) throw new HttpError(409, 'DERIVED_CONFIG_READ_ONLY', 'این کانفیگ از Subscription ساخته شده است؛ برای حذف آن خود Subscription را مدیریت کنید.');
  getDb().prepare('DELETE FROM configs WHERE id=?').run(c.id);
  audit(`admin:${ctx.admin.username}`, 'config.delete', `config:${c.id}`, { name: c.name }, ctx.ip);
  return { ok: true };
});

// ---- Subscription URLs (config source only)
const subView = (x) => ({ id: x.id, name: x.name, url: x.url, country: x.country, priority: x.priority, scope: x.scope,
  user_ids: JSON.parse(x.user_ids || '[]'), group_ids: JSON.parse(x.group_ids || '[]'), enabled: !!x.enabled,
  last_fetch_at: x.last_fetch_at, last_error: x.last_error, last_count: x.last_count,
  config_count: getDb().prepare('SELECT COUNT(*) n FROM configs WHERE subscription_id=?').get(x.id).n });
function parseSubBody(b, partial) {
  const opt = { optional: partial };
  const url = v.str(b.url, 'آدرس Subscription', { min: 8, max: 2000, ...opt });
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
  const refresh = await subs.refreshSubscription(x);
  return { subscription: subView(getDb().prepare('SELECT * FROM subscriptions WHERE id=?').get(x.id)), refresh };
});
r.delete('/api/admin/subscriptions/:id', requireAdmin, (ctx) => {
  const res = tx((db) => { db.prepare('DELETE FROM configs WHERE subscription_id=?').run(+ctx.params.id); return db.prepare('DELETE FROM subscriptions WHERE id=?').run(+ctx.params.id); });
  if (!res.changes) throw new HttpError(404, 'NOT_FOUND', 'Subscription پیدا نشد');
  audit(`admin:${ctx.admin.username}`, 'subscription.delete', `subscription:${ctx.params.id}`, null, ctx.ip);
  return { ok: true };
});

// Legacy 3X-UI endpoints are disabled. Existing rows are preserved, never contacted.
r.get('/api/admin/servers', requireAdmin, () => ({ servers: [] }));
r.post('/api/admin/servers', requireAdmin, () => { throw new HttpError(410, 'XUI_DISABLED', 'مدیریت 3X-UI غیرفعال است.'); });
r.put('/api/admin/servers/:id', requireAdmin, () => { throw new HttpError(410, 'XUI_DISABLED', 'مدیریت 3X-UI غیرفعال است.'); });
r.delete('/api/admin/servers/:id', requireAdmin, () => { throw new HttpError(410, 'XUI_DISABLED', 'رکوردهای قدیمی برای جلوگیری از حذف ناخواسته حفظ شده‌اند.'); });
r.get('/api/admin/servers/:id/inbounds', requireAdmin, () => { throw new HttpError(410, 'XUI_DISABLED', 'اتصال به 3X-UI غیرفعال است.'); });
r.post('/api/admin/stats/sync', requireAdmin, async (ctx) => {
  const result = await stats.syncAll(() => {});
  audit(`admin:${ctx.admin.username}`, 'stats.manual_sync', null, result, ctx.ip);
  return result;
});

r.get('/api/admin/audit', requireAdmin, (ctx) => {
  const limit = Math.min(500, Math.max(1, Number(ctx.query.get('limit')) || 100));
  return { logs: getDb().prepare('SELECT * FROM audit_logs ORDER BY id DESC LIMIT ?').all(limit) };
});


/* Independent read-only provider integrations. API keys are encrypted at rest.
 * These adapters only read external account state; they never provision or mutate
 * users on Guard/PasarGuard. */
function saveProviderSettings(ctx, provider, adapter, errorCode) {
  return (async () => {
    const body=ctx.body||{};
    let baseUrl;
    try { baseUrl=adapter.normalizeBaseUrl(body.base_url); }
    catch { throw new HttpError(400,'VALIDATION','آدرس پنل باید HTTPS و فقط شامل دامنه باشد'); }
    const previous=adapter.getStoredSettings();
    let apiKey, encrypted;
    if(typeof body.api_key==='string' && body.api_key.trim()) {
      apiKey=body.api_key.trim();
      if(apiKey.length>4096) throw new HttpError(400,'VALIDATION','کلید API نامعتبر است');
      encrypted=sec.encryptSecret(apiKey);
    } else if(previous) {
      encrypted=previous.api_key_enc;
      try { apiKey=sec.decryptSecret(encrypted); }
      catch { throw new HttpError(500,errorCode,'خواندن کلید رمزگذاری‌شده ناموفق بود'); }
    } else throw new HttpError(400,'VALIDATION','کلید API الزامی است');
    try { await adapter.testConnection(baseUrl,apiKey); }
    catch { throw new HttpError(502,errorCode,'اتصال به پنل تأیید نشد؛ تنظیمات ذخیره نشد'); }
    const now=Date.now();
    getDb().prepare(`INSERT INTO ${provider}_settings(id,base_url,api_key_enc,updated_at) VALUES(1,?,?,?)
      ON CONFLICT(id) DO UPDATE SET base_url=excluded.base_url,api_key_enc=excluded.api_key_enc,updated_at=excluded.updated_at`)
      .run(baseUrl,encrypted,now);
    audit(`admin:${ctx.admin.username}`,provider+'.settings.update',null,{base_url:baseUrl,tested:true},ctx.ip);
    return {ok:true,configured:true,base_url:baseUrl,updated_at:now};
  })();
}

r.get('/api/admin/pasarguard/status',requireAdmin,()=>{
  const cfg=pg.getStoredSettings(),db=getDb();
  return {configured:!!cfg,base_url:cfg?.base_url||null,updated_at:cfg?.updated_at||null,
    mapping_count:Number(db.prepare('SELECT COUNT(*) n FROM pasarguard_mappings').get().n),
    last_sync_at:db.prepare('SELECT MAX(synced_at) t FROM pasarguard_usage').get().t||null};
});
r.put('/api/admin/pasarguard/settings',requireAdmin,ctx=>saveProviderSettings(ctx,'pasarguard',pg,'PASARGUARD_CONFIG'));
r.get('/api/admin/pasarguard/users',requireAdmin,async()=>{
  const cfg=pg.getStoredSettings();if(!cfg)throw new HttpError(400,'PASARGUARD_CONFIG','ابتدا تنظیمات PasarGuard را ثبت کنید');
  try{return {users:await pg.listSafeUsers(cfg.base_url,sec.decryptSecret(cfg.api_key_enc))};}
  catch{throw new HttpError(502,'PASARGUARD_ERROR','دریافت فهرست کاربران PasarGuard ناموفق بود');}
});
r.get('/api/admin/pasarguard/mappings',requireAdmin,()=>({mappings:getDb().prepare(`
  SELECT m.user_id,u.username,m.pasarguard_user_id,x.status,x.data_limit_bytes,x.used_traffic_bytes,x.expire_at,x.synced_at
  FROM pasarguard_mappings m JOIN users u ON u.id=m.user_id LEFT JOIN pasarguard_usage x ON x.user_id=m.user_id ORDER BY m.user_id`).all()}));
r.put('/api/admin/pasarguard/mappings/:id',requireAdmin,async ctx=>{
  const userId=v.int(ctx.params.id,'شناسه کاربر',{min:1});getUserOr404(userId);
  const externalId=String((ctx.body||{}).pasarguard_user_id??'').trim();
  if(!externalId||externalId.length>200)throw new HttpError(400,'VALIDATION','شناسه کاربر PasarGuard نامعتبر است');
  const cfg=pg.getStoredSettings();if(!cfg)throw new HttpError(400,'PASARGUARD_CONFIG','ابتدا تنظیمات PasarGuard را ثبت کنید');
  let users;try{users=await pg.listSafeUsers(cfg.base_url,sec.decryptSecret(cfg.api_key_enc));}
  catch{throw new HttpError(502,'PASARGUARD_ERROR','بررسی شناسه PasarGuard ناموفق بود');}
  if(!users.some(x=>String(x.id)===externalId))throw new HttpError(400,'VALIDATION','این شناسه در فهرست PasarGuard وجود ندارد');
  const db=getDb(),occupied=db.prepare('SELECT user_id FROM pasarguard_mappings WHERE pasarguard_user_id=? AND user_id<>?').get(externalId,userId);
  if(occupied)throw new HttpError(409,'MAPPING_EXISTS','این حساب قبلاً به کاربر دیگری متصل شده است');
  const now=Date.now();db.prepare('DELETE FROM pasarguard_usage WHERE user_id=?').run(userId);
  db.prepare(`INSERT INTO pasarguard_mappings(user_id,pasarguard_user_id,created_at,updated_at) VALUES(?,?,?,?)
    ON CONFLICT(user_id) DO UPDATE SET pasarguard_user_id=excluded.pasarguard_user_id,updated_at=excluded.updated_at`).run(userId,externalId,now,now);
  audit(`admin:${ctx.admin.username}`,'pasarguard.mapping.set',userId,{pasarguard_user_id:externalId},ctx.ip);
  return {ok:true,user_id:userId,pasarguard_user_id:externalId};
});
r.delete('/api/admin/pasarguard/mappings/:id',requireAdmin,ctx=>{
  const id=v.int(ctx.params.id,'شناسه کاربر',{min:1}),db=getDb();
  if(!db.prepare('SELECT 1 FROM pasarguard_mappings WHERE user_id=?').get(id))throw new HttpError(404,'NOT_FOUND','نگاشت PasarGuard پیدا نشد');
  db.prepare('DELETE FROM pasarguard_usage WHERE user_id=?').run(id);db.prepare('DELETE FROM pasarguard_mappings WHERE user_id=?').run(id);
  audit(`admin:${ctx.admin.username}`,'pasarguard.mapping.delete',id,null,ctx.ip);return {ok:true};
});
r.post('/api/admin/pasarguard/sync',requireAdmin,async ctx=>{
  let result;try{result=await pg.syncMappedUsage();}catch{throw new HttpError(502,'PASARGUARD_SYNC','همگام‌سازی PasarGuard ناموفق بود');}
  audit(`admin:${ctx.admin.username}`,'pasarguard.usage.sync',null,result,ctx.ip);return result;
});

r.get('/api/admin/guard/status',requireAdmin,()=>{
  const cfg=guardPanel.getStoredSettings(),db=getDb();
  return {configured:!!cfg,base_url:cfg?.base_url||null,updated_at:cfg?.updated_at||null,
    mapping_count:Number(db.prepare('SELECT COUNT(*) n FROM guard_mappings').get().n),
    last_sync_at:db.prepare('SELECT MAX(synced_at) t FROM guard_usage').get().t||null};
});
r.put('/api/admin/guard/settings',requireAdmin,ctx=>saveProviderSettings(ctx,'guard',guardPanel,'GUARD_CONFIG'));
r.get('/api/admin/guard/users',requireAdmin,async()=>{
  const cfg=guardPanel.getStoredSettings();if(!cfg)throw new HttpError(400,'GUARD_CONFIG','ابتدا تنظیمات Guard را ثبت کنید');
  try{return {users:await guardPanel.listSubscriptions(cfg.base_url,sec.decryptSecret(cfg.api_key_enc))};}
  catch{throw new HttpError(502,'GUARD_ERROR','دریافت فهرست اشتراک‌های Guard ناموفق بود');}
});
r.get('/api/admin/guard/mappings',requireAdmin,()=>({mappings:getDb().prepare(`
  SELECT m.user_id,u.username,m.guard_subscription_id,m.guard_username,x.enabled,x.activated,x.total_usage_raw,
    x.limit_usage_raw,x.limit_expire_raw,x.expired_at,x.last_online_at,x.traffic_usage_raw,x.points_json,x.synced_at
  FROM guard_mappings m JOIN users u ON u.id=m.user_id LEFT JOIN guard_usage x ON x.user_id=m.user_id ORDER BY m.user_id`).all()}));
r.put('/api/admin/guard/mappings/:id',requireAdmin,async ctx=>{
  const userId=v.int(ctx.params.id,'شناسه کاربر',{min:1});getUserOr404(userId);
  const raw=(ctx.body||{}).guard_subscription_id,id=Number(raw);
  if((typeof raw!=='string'&&typeof raw!=='number')||!Number.isSafeInteger(id)||id<=0)throw new HttpError(400,'VALIDATION','شناسه اشتراک Guard نامعتبر است');
  const cfg=guardPanel.getStoredSettings();if(!cfg)throw new HttpError(400,'GUARD_CONFIG','ابتدا تنظیمات Guard را ثبت کنید');
  let users;try{users=await guardPanel.listSubscriptions(cfg.base_url,sec.decryptSecret(cfg.api_key_enc));}
  catch{throw new HttpError(502,'GUARD_ERROR','بررسی اشتراک Guard ناموفق بود');}
  const external=users.find(x=>x.id===id);if(!external)throw new HttpError(400,'VALIDATION','این اشتراک در Guard وجود ندارد');
  const db=getDb(),occupied=db.prepare('SELECT user_id FROM guard_mappings WHERE guard_subscription_id=? AND user_id<>?').get(id,userId);
  if(occupied)throw new HttpError(409,'MAPPING_EXISTS','این اشتراک قبلاً به کاربر دیگری متصل شده است');
  const now=Date.now();db.prepare('DELETE FROM guard_usage WHERE user_id=?').run(userId);
  db.prepare(`INSERT INTO guard_mappings(user_id,guard_subscription_id,guard_username,created_at,updated_at) VALUES(?,?,?,?,?)
    ON CONFLICT(user_id) DO UPDATE SET guard_subscription_id=excluded.guard_subscription_id,guard_username=excluded.guard_username,updated_at=excluded.updated_at`)
    .run(userId,id,external.username,now,now);
  audit(`admin:${ctx.admin.username}`,'guard.mapping.set',userId,{guard_subscription_id:id},ctx.ip);return {ok:true,user_id:userId,guard_subscription_id:id};
});
r.delete('/api/admin/guard/mappings/:id',requireAdmin,ctx=>{
  const id=v.int(ctx.params.id,'شناسه کاربر',{min:1}),db=getDb();
  if(!db.prepare('SELECT 1 FROM guard_mappings WHERE user_id=?').get(id))throw new HttpError(404,'NOT_FOUND','نگاشت Guard پیدا نشد');
  db.prepare('DELETE FROM guard_usage WHERE user_id=?').run(id);db.prepare('DELETE FROM guard_mappings WHERE user_id=?').run(id);
  audit(`admin:${ctx.admin.username}`,'guard.mapping.delete',id,null,ctx.ip);return {ok:true};
});
r.post('/api/admin/guard/sync',requireAdmin,async ctx=>{
  const cfg=guardPanel.getStoredSettings();if(!cfg)throw new HttpError(400,'GUARD_CONFIG','ابتدا تنظیمات Guard را ثبت کنید');
  let result;try{result=await guardPanel.syncMappedUsage(cfg.base_url,sec.decryptSecret(cfg.api_key_enc));}
  catch{throw new HttpError(502,'GUARD_SYNC','همگام‌سازی Guard ناموفق بود');}
  audit(`admin:${ctx.admin.username}`,'guard.usage.sync',null,result,ctx.ip);return result;
});

module.exports = { router: r, limiter };
