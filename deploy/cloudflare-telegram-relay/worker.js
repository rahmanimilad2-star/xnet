// XNET Telegram Bot API relay (Cloudflare Worker).
// The bot token is never stored here: it arrives in the request path from the
// panel server and is forwarded to Telegram. A shared secret header keeps
// this from becoming an open proxy. Nothing is logged.
const BOT_PATH = /^\/bot[^/]+\/[A-Za-z]+$/;

function secretMatches(provided, expected) {
  if (!provided || !expected || provided.length !== expected.length) return false;
  let diff = 0;
  for (let i = 0; i < provided.length; i++) diff |= provided.charCodeAt(i) ^ expected.charCodeAt(i);
  return diff === 0;
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (!BOT_PATH.test(url.pathname)) {
      return new Response('not found', { status: 404 });
    }
    if (!secretMatches(request.headers.get('x-relay-secret'), env.RELAY_SECRET)) {
      return new Response('unauthorized', { status: 401 });
    }
    const headers = new Headers();
    const contentType = request.headers.get('content-type');
    if (contentType) headers.set('content-type', contentType);
    const init = { method: request.method, headers };
    if (request.method !== 'GET' && request.method !== 'HEAD') {
      init.body = await request.arrayBuffer();
    }
    const upstream = await fetch(`https://api.telegram.org${url.pathname}${url.search}`, init);
    return new Response(upstream.body, {
      status: upstream.status,
      headers: { 'content-type': upstream.headers.get('content-type') || 'application/json' },
    });
  },
};
