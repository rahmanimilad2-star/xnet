'use strict';
const { isIP } = require('node:net');
// Parse & validate VLESS / VMess / Trojan / Shadowsocks share links and
// convert them into an Xray-core outbound object (tag: "proxy").

class LinkError extends Error {}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const HOST_RE = /^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\.)*[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$/i;
const IPV4_RE = /^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$/;
const SS_METHODS = new Set([
  'aes-128-gcm', 'aes-256-gcm', 'chacha20-poly1305', 'chacha20-ietf-poly1305',
  'xchacha20-poly1305', 'xchacha20-ietf-poly1305',
  '2022-blake3-aes-128-gcm', '2022-blake3-aes-256-gcm', '2022-blake3-chacha20-poly1305', ]);
const NETWORKS = new Set(['tcp', 'raw', 'ws', 'grpc', 'httpupgrade', 'xhttp', 'splithttp']);

function b64decode(s) {
  let t = String(s).trim().replace(/-/g, '+').replace(/_/g, '/');
  while (t.length % 4) t += '=';
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(t)) throw new LinkError('base64 نامعتبر است');
  return Buffer.from(t, 'base64').toString('utf8');
}
function checkHost(h) {
  const host = String(h || '').replace(/^\[|\]$/g, '');
  if (!host) throw new LinkError('آدرس سرور خالی است');
  const isV6 = host.includes(':');
  if (!isV6 && !IPV4_RE.test(host) && !HOST_RE.test(host)) throw new LinkError(`آدرس سرور نامعتبر است: ${host}`);
  return host;
}
function checkPort(p) {
  const n = Number(p);
  if (!Number.isInteger(n) || n < 1 || n > 65535) throw new LinkError(`پورت نامعتبر است: ${p}`);
  return n;
}
function decodeName(hash) {
  if (!hash) return '';
  try { return decodeURIComponent(hash.replace(/^#/, '')); } catch { return hash.replace(/^#/, ''); }
}

function buildStream(o) {
  let network = (o.type || 'tcp').toLowerCase();
  if (network === 'raw') network = 'tcp';
  if (network === 'splithttp') network = 'xhttp';
  if (!NETWORKS.has(network)) throw new LinkError(`نوع انتقال پشتیبانی نمی‌شود: ${network}`);
  const security = (o.security || 'none').toLowerCase();
  if (!['none', 'tls', 'reality', ''].includes(security)) throw new LinkError(`نوع امنیت پشتیبانی نمی‌شود: ${security}`);

  const s = { network, security: security || 'none' };
  const path = o.path || (network === 'grpc' ? '' : '/');
  const host = o.host || '';

  if (network === 'tcp' && (o.headerType || '').toLowerCase() === 'http') {
    s.tcpSettings = { header: { type: 'http', request: { path: path.split(','), headers: host ? { Host: host.split(',') } : {} } } };
  } else if (network === 'ws') {
    s.wsSettings = { path, ...(host ? { host } : {}) };
  } else if (network === 'grpc') {
    s.grpcSettings = { serviceName: o.serviceName || o.path || '', multiMode: (o.mode || '') === 'multi', ...(o.authority ? { authority: o.authority } : {}) };
  } else if (network === 'httpupgrade') {
    s.httpupgradeSettings = { path, ...(host ? { host } : {}) };
  } else if (network === 'xhttp') {
    s.xhttpSettings = { path, ...(host ? { host } : {}), mode: o.mode || 'auto' };
  }

  if (s.security === 'tls') {
    s.tlsSettings = {
      serverName: o.sni || host || '',
      ...(o.fp ? { fingerprint: o.fp } : {}),
      ...(o.alpn ? { alpn: o.alpn.split(',').map((x) => x.trim()).filter(Boolean) } : {}),
      allowInsecure: false,
    };
  } else if (s.security === 'reality') {
    if (!o.pbk) throw new LinkError('برای REALITY پارامتر pbk (کلید عمومی) لازم است');
    s.realitySettings = {
      serverName: o.sni || '',
      fingerprint: o.fp || 'chrome',
      publicKey: o.pbk,
      shortId: o.sid || '',
      spiderX: o.spx || '',
    };
  }
  return s;
}

function parseUrlLike(link) {
  let u;
  try { u = new URL(link); } catch { throw new LinkError('ساختار لینک نامعتبر است'); }
  const q = Object.fromEntries(u.searchParams.entries());
  return { u, q };
}

function parseVless(link) {
  const { u, q } = parseUrlLike(link);
  const id = decodeURIComponent(u.username);
  if (!UUID_RE.test(id)) throw new LinkError('UUID در لینک VLESS نامعتبر است');
  const address = checkHost(u.hostname);
  const port = checkPort(u.port);
  const encryption = q.encryption || 'none';
  if (encryption.length > 4096) throw new LinkError('مقدار encryption در لینک VLESS نامعتبر است');
  const user = { id, encryption, ...(q.flow ? { flow: q.flow } : {}) };
  return {
    protocol: 'vless', name: decodeName(u.hash), address, port,
    outbound: { tag: 'proxy', protocol: 'vless', settings: { vnext: [{ address, port, users: [user] }] }, streamSettings: buildStream(q) },
  };
}

function parseVmess(link) {
  let j;
  try { j = JSON.parse(b64decode(link.slice('vmess://'.length))); } catch (e) {
    throw new LinkError(e instanceof LinkError ? e.message : 'محتوای JSON لینک VMess نامعتبر است');
  }
  if (!UUID_RE.test(String(j.id || ''))) throw new LinkError('UUID در لینک VMess نامعتبر است');
  const address = checkHost(j.add);
  const port = checkPort(j.port);
  const stream = buildStream({
    type: j.net, security: j.tls, host: j.host, path: j.path, sni: j.sni, alpn: j.alpn, fp: j.fp,
    headerType: j.type, serviceName: j.net === 'grpc' ? j.path : undefined, mode: j.type === 'multi' ? 'multi' : undefined,
    allowInsecure: undefined,
  });
  return {
    protocol: 'vmess', name: j.ps || '', address, port,
    outbound: { tag: 'proxy', protocol: 'vmess', settings: { vnext: [{ address, port, users: [{ id: j.id, alterId: Number(j.aid || 0), security: ['auto','aes-128-gcm','chacha20-poly1305'].includes(String(j.scy || 'auto').toLowerCase()) ? String(j.scy || 'auto').toLowerCase() : (() => { throw new LinkError('روش رمزنگاری VMess پشتیبانی نمی‌شود'); })() }] }] }, streamSettings: stream },
  };
}

function parseTrojan(link) {
  const { u, q } = parseUrlLike(link);
  const password = decodeURIComponent(u.username);
  if (!password) throw new LinkError('رمز Trojan خالی است');
  const address = checkHost(u.hostname);
  const port = checkPort(u.port);
  if (!q.security) q.security = 'tls';
  if (q.security === 'none') throw new LinkError('Trojan بدون TLS پشتیبانی نمی‌شود');
  return {
    protocol: 'trojan', name: decodeName(u.hash), address, port,
    outbound: { tag: 'proxy', protocol: 'trojan', settings: { servers: [{ address, port, password }] }, streamSettings: buildStream(q) },
  };
}

function parseShadowsocks(link) {
  const hashIdx = link.indexOf('#');
  const name = hashIdx >= 0 ? decodeName(link.slice(hashIdx)) : '';
  let body = link.slice('ss://'.length, hashIdx >= 0 ? hashIdx : undefined);
  const qIdx = body.indexOf('?');
  const query = qIdx >= 0 ? new URLSearchParams(body.slice(qIdx + 1)) : new URLSearchParams();
  if (qIdx >= 0) body = body.slice(0, qIdx);
  if (query.get('plugin')) throw new LinkError('پلاگین‌های Shadowsocks پشتیبانی نمی‌شوند');

  let method, password, hostPort;
  const at = body.lastIndexOf('@');
  if (at >= 0) { // SIP002: userinfo@host:port (userinfo base64 or url-encoded)
    const userinfo = decodeURIComponent(body.slice(0, at));
    hostPort = body.slice(at + 1).replace(/\/$/, '');
    const plain = userinfo.includes(':') ? userinfo : b64decode(userinfo);
    const c = plain.indexOf(':');
    if (c < 0) throw new LinkError('بخش method:password در لینک SS نامعتبر است');
    method = plain.slice(0, c); password = plain.slice(c + 1);
  } else { // legacy: base64(method:password@host:port)
    const plain = b64decode(body);
    const a = plain.lastIndexOf('@');
    if (a < 0) throw new LinkError('لینک SS نامعتبر است');
    const c = plain.indexOf(':');
    method = plain.slice(0, c); password = plain.slice(c + 1, a); hostPort = plain.slice(a + 1);
  }
  method = (method || '').toLowerCase();
  if (!SS_METHODS.has(method)) throw new LinkError(`روش رمزنگاری SS پشتیبانی نمی‌شود: ${method}`);
  if (!password) throw new LinkError('رمز SS خالی است');
  const m = hostPort.match(/^\[?([^\]]+?)\]?:(\d+)$/);
  if (!m) throw new LinkError('آدرس/پورت لینک SS نامعتبر است');
  const address = checkHost(m[1]);
  const port = checkPort(m[2]);
  return {
    protocol: 'shadowsocks', name, address, port,
    outbound: { tag: 'proxy', protocol: 'shadowsocks', settings: { servers: [{ address, port, method, password }] }, streamSettings: { network: 'tcp', security: 'none' } },
  };
}


// Internal representation for a validated Xray proxy outbound.
function encodeXrayOutbound(name, outbound) {
  const payload = Buffer.from(JSON.stringify({
    name: String(name || '').slice(0, 100),
    outbound,
  })).toString('base64url');
  return `xrayoutbound://${payload}`;
}


function validateWgKey(value, label) {
  if (typeof value !== 'string') {
    throw new LinkError(`${label} در WireGuard نامعتبر است`);
  }
  const key = value.trim();
  if (/^[0-9a-f]{64}$/i.test(key)) return key;

  if (!/^[A-Za-z0-9+/_-]{43}=?$/.test(key)) {
    throw new LinkError(`${label} در WireGuard نامعتبر است`);
  }
  const decoded = Buffer.from(
    key.replace(/-/g, '+').replace(/_/g, '/'),
    'base64'
  );
  if (decoded.length !== 32) {
    throw new LinkError(`${label} در WireGuard نامعتبر است`);
  }
  return key;
}

function validateWgIp(value, label, requirePrefix = false) {
  if (typeof value !== 'string' || !value.trim()) {
    throw new LinkError(`${label} در WireGuard نامعتبر است`);
  }
  const parts = value.trim().split('/');
  if (parts.length > 2 || !isIP(parts[0])) {
    throw new LinkError(`${label} در WireGuard نامعتبر است`);
  }
  if (requirePrefix && parts.length !== 2) {
    throw new LinkError(`${label} باید CIDR معتبر باشد`);
  }
  if (parts.length === 2) {
    if (!/^\d+$/.test(parts[1])) {
      throw new LinkError(`${label} در WireGuard نامعتبر است`);
    }
    const prefix = Number(parts[1]);
    const max = isIP(parts[0]) === 4 ? 32 : 128;
    if (prefix < 0 || prefix > max) {
      throw new LinkError(`${label} در WireGuard نامعتبر است`);
    }
  }
  return value.trim();
}

function parseWgEndpoint(endpoint) {
  if (typeof endpoint !== 'string' || !endpoint.trim()) {
    throw new LinkError('endpoint در WireGuard خالی یا نامعتبر است');
  }
  let u;
  try {
    u = new URL(`udp://${endpoint.trim()}`);
  } catch {
    throw new LinkError('endpoint در WireGuard نامعتبر است');
  }
  if (u.username || u.password || u.pathname != '' && u.pathname != '/' || u.search || u.hash) {
    throw new LinkError('endpoint در WireGuard نامعتبر است');
  }
  const address = checkHost(u.hostname);
  const port = checkPort(u.port);
  return { address, port };
}

function validateWireGuard(outbound) {
  const settings = outbound.settings;
  if (!settings || typeof settings !== 'object' || Array.isArray(settings)) {
    throw new LinkError('ساختار settings در WireGuard نامعتبر است');
  }

  validateWgKey(settings.secretKey, 'کلید خصوصی');

  if (settings.address !== undefined) {
    if (!Array.isArray(settings.address) || settings.address.length === 0) {
      throw new LinkError('address در WireGuard نامعتبر است');
    }
    settings.address.forEach((ip) => validateWgIp(ip, 'address'));
  }

  if (!Array.isArray(settings.peers) || settings.peers.length === 0) {
    throw new LinkError('حداقل یک peer در WireGuard لازم است');
  }

  const first = parseWgEndpoint(settings.peers[0].endpoint);

  for (const peer of settings.peers) {
    if (!peer || typeof peer !== 'object' || Array.isArray(peer)) {
      throw new LinkError('ساختار peer در WireGuard نامعتبر است');
    }
    validateWgKey(peer.publicKey, 'کلید عمومی');

    if (peer.preSharedKey !== undefined && peer.preSharedKey !== '') {
      validateWgKey(peer.preSharedKey, 'کلید اشتراکی');
    }
    parseWgEndpoint(peer.endpoint);

    if (peer.keepAlive !== undefined &&
        (!Number.isInteger(peer.keepAlive) ||
         peer.keepAlive < 0 || peer.keepAlive > 65535)) {
      throw new LinkError('keepAlive در WireGuard نامعتبر است');
    }

    if (peer.allowedIPs !== undefined) {
      if (!Array.isArray(peer.allowedIPs) || peer.allowedIPs.length === 0) {
        throw new LinkError('allowedIPs در WireGuard نامعتبر است');
      }
      peer.allowedIPs.forEach((ip) => validateWgIp(ip, 'allowedIPs', true));
    }
  }

  if (settings.mtu !== undefined &&
      (!Number.isInteger(settings.mtu) || settings.mtu < 576 || settings.mtu > 9000)) {
    throw new LinkError('mtu در WireGuard نامعتبر است');
  }

  if (settings.reserved !== undefined &&
      (!Array.isArray(settings.reserved) ||
       settings.reserved.length !== 3 ||
       settings.reserved.some((n) => !Number.isInteger(n) || n < 0 || n > 255))) {
    throw new LinkError('reserved در WireGuard باید شامل سه عدد بین 0 تا 255 باشد');
  }

  if (settings.remoteDNS !== undefined) {
    if (!Array.isArray(settings.remoteDNS)) {
      throw new LinkError('remoteDNS در WireGuard نامعتبر است');
    }
    settings.remoteDNS.forEach((ip) => {
      if (typeof ip !== 'string' || !isIP(ip)) {
        throw new LinkError('آدرس remoteDNS در WireGuard نامعتبر است');
      }
    });
  }

  if (settings.noKernelTun !== undefined &&
      typeof settings.noKernelTun !== 'boolean') {
    throw new LinkError('noKernelTun در WireGuard نامعتبر است');
  }

  return first;
}

function parseXrayOutbound(link) {
  const token = link.slice('xrayoutbound://'.length);
  if (!token || !/^[A-Za-z0-9_-]+$/.test(token)) {
    throw new LinkError('قالب داخلی outbound نامعتبر است');
  }

  let envelope;
  try {
    envelope = JSON.parse(Buffer.from(token, 'base64url').toString('utf8'));
  } catch {
    throw new LinkError('JSON داخلی outbound نامعتبر است');
  }

  if (!envelope || typeof envelope !== 'object' ||
      !envelope.outbound || typeof envelope.outbound !== 'object') {
    throw new LinkError('outbound در قالب داخلی وجود ندارد');
  }

  const outbound = JSON.parse(JSON.stringify(envelope.outbound));
  const protocol = String(outbound.protocol || '').toLowerCase();
  if (!['vless', 'shadowsocks', 'wireguard'].includes(protocol)) {
    throw new LinkError(`پروتکل JSON پشتیبانی نمی‌شود: ${protocol || 'نامشخص'}`);
  }

  // Normalize flattened provider JSON into standard Xray outbound settings.
  if (!outbound.settings || typeof outbound.settings !== 'object' ||
      Array.isArray(outbound.settings)) {
    throw new LinkError('settings در JSON نامعتبر است');
  }

  if (protocol === 'vless' && !outbound.settings.vnext &&
      outbound.settings.id !== undefined) {
    const flat = outbound.settings;
    const user = {};
    for (const key of ['id', 'encryption', 'flow', 'level', 'security']) {
      if (flat[key] !== undefined) user[key] = flat[key];
    }
    outbound.settings = {
      ...outbound.settings,
      vnext: [{
        address: flat.address,
        port: flat.port,
        users: [user],
      }],
    };
  }

  if (protocol === 'shadowsocks' && !outbound.settings.servers &&
      outbound.settings.method !== undefined) {
    const flat = outbound.settings;
    outbound.settings = {
      ...outbound.settings,
      servers: [{
        address: flat.address,
        port: flat.port,
        method: flat.method,
        password: flat.password,
      }],
    };
  }

  let address;
  let port;

  if (protocol === 'vless') {
    const server = outbound.settings?.vnext?.[0];
    const users = server?.users;
    if (!server || !Array.isArray(users) || users.length === 0) {
      throw new LinkError('ساختار VLESS در JSON نامعتبر است');
    }
    address = checkHost(server.address);
    port = checkPort(server.port);

    for (const user of users) {
      if (!UUID_RE.test(String(user?.id || ''))) {
        throw new LinkError('UUID در JSON VLESS نامعتبر است');
      }
      if (user.encryption !== undefined &&
          (typeof user.encryption !== 'string' || user.encryption.length > 4096)) {
        throw new LinkError('مقدار encryption در JSON VLESS نامعتبر است');
      }
    }
    // Preserve encryption, flow and all original stream settings unchanged.
  } else if (protocol === 'shadowsocks') {
    const server = outbound.settings?.servers?.[0];
    if (!server) throw new LinkError('ساختار Shadowsocks در JSON نامعتبر است');
    address = checkHost(server.address);
    port = checkPort(server.port);
    if (!SS_METHODS.has(String(server.method || '').toLowerCase())) {
      throw new LinkError('روش رمزنگاری Shadowsocks پشتیبانی نمی‌شود');
    }
    if (typeof server.password !== 'string' || !server.password) {
      throw new LinkError('رمز Shadowsocks در JSON خالی است');
    }
  } else {
    const endpoint = validateWireGuard(outbound);
    address = endpoint.address;
    port = endpoint.port;
  }

  const stream = outbound.streamSettings;
  if (protocol !== 'wireguard' && stream !== undefined && stream !== null) {
    if (typeof stream !== 'object' || Array.isArray(stream)) {
      throw new LinkError('streamSettings در JSON نامعتبر است');
    }
    const network = String(stream.network || 'tcp').toLowerCase();
    const security = String(stream.security || 'none').toLowerCase();
    if (!NETWORKS.has(network)) {
      throw new LinkError(`نوع انتقال JSON پشتیبانی نمی‌شود: ${network}`);
    }
    if (!['none', 'tls', 'reality', ''].includes(security)) {
      throw new LinkError(`نوع امنیت JSON پشتیبانی نمی‌شود: ${security}`);
    }
  }

  outbound.tag = 'proxy';
  return {
    protocol,
    name: String(envelope.name || '').slice(0, 100),
    address,
    port,
    outbound,
  };
}

function parseLink(raw) {
  const link = String(raw || '').trim();
  if (!link) throw new LinkError('لینک خالی است');
  if (link.length > 32768) throw new LinkError('لینک بیش از حد طولانی است');
  const scheme = link.split('://')[0].toLowerCase();
  switch (scheme) {
    case 'xrayoutbound': return parseXrayOutbound(link);
    case 'vless': return parseVless(link);
    case 'vmess': return parseVmess(link);
    case 'trojan': return parseTrojan(link);
    case 'ss': return parseShadowsocks(link);
    default: throw new LinkError(`پروتکل پشتیبانی نمی‌شود: ${scheme || 'نامشخص'}`);
  }
}

const mask = (v) => (v ? `${String(v).slice(0, 8)}…` : '');

/** Human-readable summary of a parsed link (credentials masked) for previews in the admin panel. */
function describeLink(p) {
  const o = p.outbound; const ss = o.streamSettings || {};
  const user = o.settings?.vnext?.[0]?.users?.[0] ||
    (p.protocol === 'vless' ? o.settings : {}) || {};
  const srv = o.settings?.servers?.[0] ||
    (p.protocol === 'shadowsocks' ? o.settings : {}) || {};
  const tls = ss.tlsSettings || ss.realitySettings || {};
  const net = ss.network;
  const ns = ss[`${net}Settings`] || {};
  return {
    protocol: p.protocol, name: p.name, address: p.address, port: p.port,
    credential: p.protocol === 'wireguard' ? '••••••••' : mask(user.id || srv.password),
    credential_type: p.protocol === 'wireguard' ? 'Private key' : (user.id ? 'UUID' : 'Password'),
    method: srv.method || user.security || null,
    flow: user.flow || null,
    network: net, security: ss.security,
    sni: tls.serverName || null,
    path: ns.path || ns.serviceName || null,
    host: ns.host || null,
  };
}

module.exports = { parseLink, describeLink, LinkError, encodeXrayOutbound };
