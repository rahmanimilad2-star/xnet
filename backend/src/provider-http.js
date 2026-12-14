'use strict';

// HTTPS-only outbound requests for external provider APIs. DNS is resolved once,
// every returned address must be public, and the selected address is pinned for
// the TLS request to prevent DNS rebinding. Redirects are deliberately disabled.
const https = require('node:https');
const { resolveSubscriptionHost } = require('./subscriptions');
const { config } = require('./config');

const MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

function getJson(urlValue, headers = {}, timeoutMs = 15000) {
  return new Promise(async (resolve, reject) => {
    let url;
    try {
      url = new URL(String(urlValue));
      if (url.protocol !== 'https:' || url.username || url.password || url.hash) {
        throw new Error('فقط آدرس HTTPS معتبر مجاز است');
      }
    } catch (error) { reject(error); return; }

    let resolved;
    try {
      resolved = await resolveSubscriptionHost(url.hostname, { allowPrivate: config.env === 'test' });
    } catch (error) { reject(error); return; }

    const req = https.get(url, {
      timeout: timeoutMs,
      headers: { Accept: 'application/json', 'User-Agent': 'XNET-Provider/1.0', ...headers },
      rejectUnauthorized: true,
      lookup: (_hostname, options, callback) => {
        if (options && options.all) callback(null, [resolved]);
        else callback(null, resolved.address, resolved.family);
      },
    }, (res) => {
      if (res.statusCode !== 200) {
        res.resume();
        reject(new Error(`Provider API HTTP ${res.statusCode}`));
        return;
      }
      const chunks = [];
      let size = 0;
      res.on('data', (chunk) => {
        size += chunk.length;
        if (size > MAX_RESPONSE_BYTES) req.destroy(new Error('پاسخ پنل بیش از حد بزرگ است'));
        else chunks.push(chunk);
      });
      res.on('aborted', () => reject(new Error('پاسخ پنل ناقص است')));
      res.on('error', reject);
      res.on('end', () => {
        if (size > MAX_RESPONSE_BYTES) return;
        try { resolve(JSON.parse(Buffer.concat(chunks).toString('utf8'))); }
        catch { reject(new Error('پاسخ JSON پنل نامعتبر است')); }
      });
    });
    req.on('timeout', () => req.destroy(new Error('Provider API timeout')));
    req.on('error', reject);
  });
}

module.exports = { getJson };
