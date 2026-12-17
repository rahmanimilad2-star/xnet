'use strict';
// Subscription URL = a remote list of share links (3X-UI "sub" server, etc.).
// The backend fetches it, validates every link and stores them as normal configs.
// The app never sees the subscription URL and never contacts it: it only receives
// ready configs from our own API.
const http = require('node:http');
const https = require('node:https');
const dns = require('node:dns').promises;
const net = require('node:net');
const crypto = require('node:crypto');
const { getDb, tx } = require('./db');
const { config } = require('./config');
const { parseLink } = require('./links');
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
      headers: { 'User-Agent': 'XNET-Subscription/1.0', Accept: '*/*' },
      rejectUnauthorized: true,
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
      res.on('data', (c) => { size += c.length; if (size > MAX_BYTES) { req.destroy(new Error('پاسخ بیش از حد بزرگ است')); return; } chunks.push(c); });
      res.on('error', reject);
      res.on('aborted', () => reject(new Error('پاسخ Subscription ناقص است')));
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
function sortKeys(value) {
  if (Array.isArray(value)) return value.map(sortKeys);
  if (value && typeof value === 'object') {
    return Object.fromEntries(Object.keys(value).sort().map((key) => [key, sortKeys(value[key])]));
  }
  return value;
}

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
  const links = []; const errors = [];
  decodeBody(body).split(/\r?\n/).map((l) => l.trim()).filter(Boolean).forEach((line, i) => {
    try { links.push({ link: line, parsed: parseLink(line) }); } catch (e) { errors.push({ line: i + 1, link: line.slice(0, 60), error: e.message }); }
  });
  return { links, errors };
}

const arr = (j) => { try { const a = JSON.parse(j || '[]'); return Array.isArray(a) ? a : []; } catch { return []; } };

/**
 * Fetch and apply one subscription. Existing configs whose link is unchanged keep their id
 * (so connected apps are not forced to reconnect); removed links are deleted; new ones inserted.
 */
async function refreshSubscription(sub, fetcher = fetchText) {
  const db = getDb();
  try {
    const { links, errors } = parseBody(await fetcher(sub.url));
    if (!links.length) throw new Error(errors.length ? `هیچ لینک معتبری نبود (${errors[0].error})` : 'Subscription خالی است');
    const now = Date.now();
    const result = tx(() => {
      const existing = db.prepare('SELECT id, link FROM configs WHERE subscription_id=?').all(sub.id);
      const fingerprint = (parsed) => crypto.createHash('sha256').update(JSON.stringify(sortKeys(parsed.outbound))).digest('hex');
      const existingFingerprints = new Map(existing.map((c) => {
        try { return [c.id, fingerprint(parseLink(c.link))]; } catch { return [c.id, `raw:${c.link}`]; }
      }));
      const keep = new Set();
      const seen = new Set();
      const uniqueLinks = [];
      let duplicates = 0;
      for (const item of links) {
        const fp = fingerprint(item.parsed);
        if (seen.has(fp)) { duplicates++; continue; }
        seen.add(fp);
        uniqueLinks.push({ ...item, fingerprint: fp });
      }
      let added = 0;
      uniqueLinks.forEach(({ link, parsed, fingerprint: fp }, i) => {
        const hit = existing.find((c) => existingFingerprints.get(c.id) === fp && !keep.has(c.id));
        const userIds = arr(sub.user_ids); const groupIds = arr(sub.group_ids);
        let id;
        if (hit) {
          id = hit.id; keep.add(id);
          db.prepare('UPDATE configs SET priority=?, scope=?, country=? WHERE id=?').run(sub.priority + i, sub.scope, sub.country || '', id);
        } else {
          const r = db.prepare(`INSERT INTO configs(name,country,link,protocol,enabled,priority,scope,subscription_id,source,created_at,updated_at)
            VALUES (?,?,?,?,?,?,?,?,'subscription',?,?)`).run(parsed.name || `${sub.name} ${i + 1}`, sub.country || '', link, parsed.protocol, sub.enabled ? 1 : 0, sub.priority + i, sub.scope, sub.id, now, now);
          id = Number(r.lastInsertRowid); keep.add(id); added++;
        }
        db.prepare('DELETE FROM config_users WHERE config_id=?').run(id);
        db.prepare('DELETE FROM config_groups WHERE config_id=?').run(id);
        for (const u of userIds) db.prepare('INSERT OR IGNORE INTO config_users(config_id,user_id) SELECT ?, id FROM users WHERE id=?').run(id, u);
        for (const g of groupIds) db.prepare('INSERT OR IGNORE INTO config_groups(config_id,group_id) SELECT ?, id FROM groups WHERE id=?').run(id, g);
      });
      const removed = existing.filter((c) => !keep.has(c.id));
      for (const c of removed) db.prepare('DELETE FROM configs WHERE id=?').run(c.id);
      db.prepare('UPDATE subscriptions SET last_fetch_at=?, last_error=?, last_count=? WHERE id=?')
        .run(now, errors.length ? `${errors.length} لینک نامعتبر رد شد` : null, uniqueLinks.length, sub.id);
      return { total: uniqueLinks.length, added, removed: removed.length, invalid: errors.length, duplicates };
    });
    return { ok: true, ...result, errors };
  } catch (e) {
    db.prepare('UPDATE subscriptions SET last_fetch_at=?, last_error=? WHERE id=?').run(Date.now(), e.message, sub.id);
    return { ok: false, error: e.message };
  }
}

async function refreshAll(log = console.log) {
  const rows = getDb().prepare('SELECT * FROM subscriptions WHERE enabled=1').all();
  const assigned = new Map();

  // Single-user subscriptions also carry private Subscription-Userinfo headers.
  // Refresh them through the user-aware path so configs and usage metadata are
  // fetched from the same upstream response. Shared subscriptions remain generic.
  for (const s of rows) {
    let ids = [];
    try { ids = JSON.parse(s.user_ids || '[]'); } catch { /* malformed assignment: generic refresh below */ }
    const userId = Array.isArray(ids) && ids.length === 1 ? Number(ids[0]) : 0;
    if (s.scope === 'users' && Number.isSafeInteger(userId) && userId > 0) {
      if (!assigned.has(userId)) assigned.set(userId, []);
      assigned.get(userId).push(s);
      continue;
    }

    const r = await refreshSubscription(s);
    if (!r.ok) log(`[subscription] ${s.name}: ${r.error}`);
    else if (r.added || r.removed) audit('system', 'subscription.refresh', `subscription:${s.id}`, { added: r.added, removed: r.removed });
  }

  // Runs server-side without requiring an app login. If upstream omits or sends
  // invalid Userinfo, preserve the previous usage values but still refresh configs.
  const userSubs = require('./user-subscription-refresh');
  for (const [userId, userSubscriptions] of assigned) {
    try {
      await userSubs.refreshUser(userId);
    } catch (e) {
      log(`[subscription-userinfo] user ${userId}: ${e.message}`);
      for (const s of userSubscriptions) {
        const r = await refreshSubscription(s);
        if (!r.ok) log(`[subscription] ${s.name}: ${r.error}`);
        else if (r.added || r.removed) audit('system', 'subscription.refresh', `subscription:${s.id}`, { added: r.added, removed: r.removed });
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

module.exports = { refreshSubscription, refreshAll, startSubscriptionRefresher, parseBody, decodeBody, fetchText, isPublicAddress, resolveSubscriptionHost };
