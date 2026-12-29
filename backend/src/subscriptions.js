'use strict';
// Subscription URL = a remote list of share links (remote subscription source).
// The backend fetches it, validates every link and stores them as normal configs.
// The app never sees the subscription URL and never contacts it: it only receives
// ready configs from our own API.
const http = require('node:http');
const https = require('node:https');
const dns = require('node:dns').promises;
const net = require('node:net');
const { getDb, tx } = require('./db');
const { config } = require('./config');
const { parseLink, encodeXrayOutbound } = require('./links');
const { audit } = require('./services');
const settings = require('./settings');

const MAX_BYTES = 2 * 1024 * 1024;

const IPV4_BLOCKED = [
  ['0.0.0.0', 8], ['10.0.0.0', 8], ['100.64.0.0', 10], ['127.0.0.0', 8],
  ['169.254.0.0', 16], ['172.16.0.0', 12], ['192.0.0.0', 24], ['192.0.2.0', 24],
  ['192.88.99.0', 24], ['192.168.0.0', 16], ['198.18.0.0', 15], ['198.51.100.0', 24],
  ['203.0.113.0', 24], ['224.0.0.0', 4], ['240.0.0.0', 4],
];

const IPV6_BLOCKED = [
  ['::', 96], ['::ffff:0:0', 96], ['64:ff9b::', 96], ['64:ff9b:1::', 48],
  ['100::', 64], ['2001::', 23], ['2001:db8::', 32], ['2002::', 16],
  ['fc00::', 7], ['fe80::', 10], ['ff00::', 8],
];

function ipv4ToBigInt(address) {
  return address.split('.').reduce((n, part) => (n << 8n) | BigInt(Number(part)), 0n);
}

function ipv6ToBigInt(address) {
  let ip = address.toLowerCase();
  if (ip.includes('.')) {
    const at = ip.lastIndexOf(':');
    const v4 = ipv4ToBigInt(ip.slice(at + 1));
    ip = ip.slice(0, at) + ':' + (v4 >> 16n).toString(16) + ':' + (v4 & 0xffffn).toString(16);
  }
  const halves = ip.split('::');
  if (halves.length > 2) return null;
  const left = halves[0] ? halves[0].split(':') : [];
  const right = halves.length === 2 && halves[1] ? halves[1].split(':') : [];
  const zeros = 8 - left.length - right.length;
  if (zeros < 0 || (halves.length === 1 && zeros !== 0)) return null;
  const groups = [...left, ...Array(zeros).fill('0'), ...right];
  if (groups.length !== 8 || groups.some((g) => !/^[0-9a-f]{1,4}$/.test(g))) return null;
  return groups.reduce((n, group) => (n << 16n) | BigInt(parseInt(group, 16)), 0n);
}

function inPrefix(address, network, prefix, bits) {
  const shift = BigInt(bits - prefix);
  return (address >> shift) === (network >> shift);
}

function isPublicAddress(address) {
  const ip = String(address || '').replace(/^\[|\]$/g, '').split('%')[0];
  const family = net.isIP(ip);
  if (family === 4) {
    const value = ipv4ToBigInt(ip);
    return !IPV4_BLOCKED.some(([network, prefix]) => inPrefix(value, ipv4ToBigInt(network), prefix, 32));
  }
  if (family === 6) {
    const value = ipv6ToBigInt(ip);
    if (value === null) return false;
    return !IPV6_BLOCKED.some(([network, prefix]) => inPrefix(value, ipv6ToBigInt(network), prefix, 128));
  }
  return false;
}

async function resolveSubscriptionHost(hostname, { allowPrivate = false } = {}) {
  const host = String(hostname || '').replace(/^\[|\]$/g, '').split('%')[0];
  const literalFamily = net.isIP(host);
  const records = literalFamily ? [{ address: host, family: literalFamily }] : await dns.lookup(host, { all: true, verbatim: true });
  if (!records.length) throw new Error('دامنه Subscription به IP معتبر resolve نشد');
  if (!allowPrivate && records.some((record) => !isPublicAddress(record.address))) {
    throw new Error('آدرس Subscription به شبکه خصوصی یا رزروشده اشاره می‌کند');
  }
  return records[0];
}
function fetchText(urlStr, redirects = 3, withHeaders = false, fromHttps = false) {
  return new Promise(async (resolve, reject) => {
    let u;
    try { u = new URL(urlStr); } catch { return reject(new Error('آدرس Subscription نامعتبر است')); }
    if (!/^https?:$/.test(u.protocol) || u.username || u.password) return reject(new Error('فقط آدرس HTTP/HTTPS معتبر و بدون اطلاعات ورود مجاز است'));
    if (fromHttps && u.protocol !== 'https:') return reject(new Error('تغییر مسیر از HTTPS به HTTP مجاز نیست'));
    let resolved;
    try {
      resolved = await resolveSubscriptionHost(u.hostname, { allowPrivate: config.env === 'test' });
    } catch (e) { return reject(e); }
    const lib = u.protocol === 'https:' ? https : http;
    const req = lib.get(u, {
      timeout: 15000,
      headers: { 'User-Agent': 'v2rayNG/1.9.0', Accept: '*/*' },
      rejectUnauthorized: !settings.get('subscription_allow_insecure_tls'),
      lookup: (_hostname, options, callback) => {
        if (options && options.all) callback(null, [resolved]);
        else callback(null, resolved.address, resolved.family);
      },
    }, (res) => {
      if ([301, 302, 303, 307, 308].includes(res.statusCode) && res.headers.location && redirects > 0) {
        res.resume();
        let next;
        try { next = new URL(res.headers.location, u); }
        catch { return reject(new Error('مسیر تغییر مسیر Subscription نامعتبر است')); }
        return resolve(fetchText(next.toString(), redirects - 1, withHeaders, fromHttps || u.protocol === 'https:'));
      }
      if (res.statusCode !== 200) { res.resume(); return reject(new Error(`HTTP ${res.statusCode}`)); }
      const chunks = []; let size = 0;
      res.on('data', (c) => { size += c.length; if (size > MAX_BYTES) { req.destroy(new Error('حجم Subscription بیش از حد مجاز است')); } else chunks.push(c); });
      res.on('end', () => {
        const body = Buffer.concat(chunks).toString('utf8');
        resolve(withHeaders ? { body, userinfo: res.headers['subscription-userinfo'] } : body);
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
  });
}

/** Subscription body is either plain links (one per line) or base64 of that. */
function decodeBody(body) {
  const t = String(body || '').trim();
  if (/^[a-z0-9]+:\/\//im.test(t)) return t;
  const compact = t.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/');
  try {
    const dec = Buffer.from(compact, 'base64').toString('utf8');
    if (/:\/\//.test(dec)) return dec;
  } catch { /* fallthrough */ }
  return t;
}

function parseBody(body) {
  const links = [];
  const errors = [];
  const decoded = decodeBody(body).trim();

  // JSON subscriptions: import only the outbound explicitly tagged "proxy".
  if (decoded.startsWith('[') || decoded.startsWith('{')) {
    let document;
    try {
      document = JSON.parse(decoded);
    } catch {
      return { links, errors: [{ line: 1, link: 'JSON subscription', error: 'ساختار JSON نامعتبر است' }] };
    }

    const configs = Array.isArray(document)
      ? document
      : (document && Array.isArray(document.outbounds) ? [document] : null);

    if (!configs) {
      return { links, errors: [{ line: 1, link: 'JSON subscription', error: 'انتظار آرایه کانفیگ‌های JSON می‌رفت' }] };
    }

    configs.forEach((item, i) => {
      try {
        if (!item || typeof item !== 'object' || Array.isArray(item) ||
            !Array.isArray(item.outbounds)) {
          throw new Error('ساختار کانفیگ JSON نامعتبر است');
        }
        const proxy = item.outbounds.find((o) => o && o.tag === 'proxy');
        if (!proxy) throw new Error('outbound با tag برابر proxy پیدا نشد');

        const link = encodeXrayOutbound(item.remarks || item.name || '', proxy);
        const parsed = parseLink(link);
        links.push({ link, parsed });
      } catch (e) {
        // Do not expose raw JSON or credentials in error details.
        errors.push({
          line: i + 1,
          link: `JSON config ${i + 1}`,
          error: e.message || 'کانفیگ JSON نامعتبر است',
        });
      }
    });
    return { links, errors };
  }

  // Existing plain-text and base64 share-link subscriptions remain supported.
  decoded.split(/\r?\n/).map((l) => l.trim()).filter(Boolean).forEach((line, i) => {
    try {
      links.push({ link: line, parsed: parseLink(line) });
    } catch (e) {
      errors.push({ line: i + 1, link: line.slice(0, 60), error: e.message });
    }
  });
  return { links, errors };
}

const arr = (j) => { try { const a = JSON.parse(j || '[]'); return Array.isArray(a) ? a : []; } catch { return []; } };


/** Apply a previously fetched and parsed subscription inside the caller's transaction.
 * Keeping this operation synchronous lets multi-subscription refreshes commit atomically.
 */
/** Severe-drop guard: a partial upstream response must not wipe most cached configs. */
function isSevereDrop(existingCount, incomingCount) {
  return existingCount >= 4 && incomingCount < existingCount * 0.5;
}

function severeDropError(existingCount, incomingCount) {
  const error = new Error(
    `افت غیرعادی تعداد کانفیگ Subscription (${incomingCount} از ${existingCount})؛ کانفیگ‌های قبلی حفظ شدند`
  );
  error.code = 'SEVERE_CONFIG_DROP';
  error.existingCount = existingCount;
  error.incomingCount = incomingCount;
  return error;
}

function applyParsedSubscription(db, sub, parsedResult, now = Date.now(), options = {}) {
  const { links, errors } = parsedResult;
  if (!Array.isArray(links) || links.length === 0) {
    throw new Error('Subscription معتبر و غیرخالی نیست');
  }
  const existing = db.prepare('SELECT id, link FROM configs WHERE subscription_id=?').all(sub.id);
  if (!options.force && isSevereDrop(existing.length, links.length)) {
    throw severeDropError(existing.length, links.length);
  }
  // Index existing links once. The former Array.find loop was O(existing × incoming).
  const byLink = new Map();
  for (const row of existing) {
    const bucket = byLink.get(row.link) || { rows: [], index: 0 };
    bucket.rows.push(row);
    byLink.set(row.link, bucket);
  }
  const keep = new Set();
  const userIds = arr(sub.user_ids);
  const groupIds = arr(sub.group_ids);
  const updateConfig = db.prepare('UPDATE configs SET priority=?, scope=?, country=? WHERE id=?');
  const insertConfig = db.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,subscription_id,source,created_at,updated_at)
    VALUES (?,?,?,?,?,?,?,?,'subscription',?,?)`);
  const deleteUsers = db.prepare('DELETE FROM config_users WHERE config_id=?');
  const deleteGroups = db.prepare('DELETE FROM config_groups WHERE config_id=?');
  const addUser = db.prepare('INSERT OR IGNORE INTO config_users(config_id,user_id) SELECT ?, id FROM users WHERE id=?');
  const addGroup = db.prepare('INSERT OR IGNORE INTO config_groups(config_id,group_id) SELECT ?, id FROM groups WHERE id=?');
  let added = 0;

  links.forEach(({ link, parsed }, i) => {
    const bucket = byLink.get(link);
    const hit = bucket && bucket.index < bucket.rows.length ? bucket.rows[bucket.index++] : null;
    let id;
    if (hit) {
      id = hit.id;
      keep.add(id);
      updateConfig.run(sub.priority + i, sub.scope, sub.country || '', id);
    } else {
      const locationName = /subscription|سابسکریپشن/i.test(parsed.name || '') ? (sub.country || 'XNET location') : (parsed.name || sub.country || 'XNET location');
      const result = insertConfig.run(locationName, sub.country || '', link,
        parsed.protocol, sub.enabled ? 1 : 0, sub.priority + i, sub.scope, sub.id, now, now);
      id = Number(result.lastInsertRowid);
      keep.add(id);
      added++;
    }
    deleteUsers.run(id);
    deleteGroups.run(id);
    for (const userId of userIds) addUser.run(id, userId);
    for (const groupId of groupIds) addGroup.run(id, groupId);
  });

  const removedRows = existing.filter((row) => !keep.has(row.id));
  const deleteConfig = db.prepare('DELETE FROM configs WHERE id=?');
  for (const row of removedRows) deleteConfig.run(row.id);
  db.prepare(`UPDATE subscriptions SET last_fetch_at=?, last_success_at=?, last_error=NULL,
      last_invalid_count=?, last_count=?, consecutive_failures=0 WHERE id=?`)
    .run(now, now, errors.length, links.length, sub.id);
  return { total: links.length, added, removed: removedRows.length, invalid: errors.length };
}

/**
 * Fetch and apply one subscription. Existing configs whose link is unchanged keep their id
 * (so connected apps are not forced to reconnect); removed links are deleted; new ones inserted.
 */
async function refreshSubscription(sub, fetcher, options = {}) {
  if (typeof fetcher !== 'function') fetcher = fetchText;
  const db = getDb();
  try {
    const { links, errors } = parseBody(await fetcher(sub.url));
    if (!links.length) throw new Error(errors.length ? `هیچ لینک معتبری نبود (${errors[0].error})` : 'Subscription خالی است');
    const now = Date.now();
    const result = tx(() => applyParsedSubscription(db, sub, { links, errors }, now, options));
    return { ok: true, ...result, errors };
  } catch (e) {
    db.prepare(`UPDATE subscriptions SET last_fetch_at=?, last_error=?, last_invalid_count=0,
        consecutive_failures=COALESCE(consecutive_failures,0)+1 WHERE id=?`)
      .run(Date.now(), e.message, sub.id);
    return { ok: false, error: e.message, code: e.code || null };
  }
}

async function refreshAll(log = console.log) {
  const subs = getDb().prepare('SELECT * FROM subscriptions WHERE enabled=1').all();
  const userGroups = new Map();
  const genericSubs = [];

  for (const s of subs) {
    let ids = [];
    try {
      ids = s.scope === 'users' ? JSON.parse(s.user_ids || '[]') : [];
    } catch {}

    if (Array.isArray(ids) && ids.length === 1 &&
        Number.isSafeInteger(Number(ids[0])) && Number(ids[0]) > 0) {
      const userId = Number(ids[0]);
      if (!userGroups.has(userId)) userGroups.set(userId, []);
      userGroups.get(userId).push(s);
    } else {
      genericSubs.push(s);
    }
  }

  const refreshGeneric = async (s) => {
    const r = await refreshSubscription(s);
    if (!r.ok) log(`[subscription] ${s.name}: ${r.error}`);
    else if (r.added || r.removed) {
      audit('system', 'subscription.refresh', `subscription:${s.id}`, {
        added: r.added, removed: r.removed
      });
    }
  };

  for (const s of genericSubs) {
    await refreshGeneric(s);
  }

  const userSubs = require('./user-subscription-refresh');

  for (const [userId, group] of userGroups) {
    try {
      await userSubs.refreshUser(userId);
      log(`[subscription] user:${userId} private usage refreshed`);
    } catch (e) {
      log(`[subscription] user:${userId} private refresh failed; using generic refresh: ${e.message}`);
      for (const s of group) {
        await refreshGeneric(s);
      }
    }
  }
}

function startSubscriptionRefresher(log = console.log) {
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
      if (settings.get('sync_enabled')) {
        await refreshAll(log);
      }
    } catch (e) {
      log(`[subscription] ${e.message}`);
    }

    const interval = settings.get('subscription_refresh_minutes');
    schedule(Math.max(1000, interval * 60000));
  };

  schedule(3000);

  return {
    stop() {
      stopped = true;
      if (timer) clearTimeout(timer);
    },
  };
}

module.exports = { refreshSubscription, refreshAll, startSubscriptionRefresher, parseBody, decodeBody, fetchText, applyParsedSubscription, isPublicAddress, resolveSubscriptionHost, isSevereDrop };
