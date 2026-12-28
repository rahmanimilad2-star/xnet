'use strict';
process.env.NODE_ENV = 'test';
process.env.JWT_SECRET = 'a'.repeat(64);
process.env.DATA_ENC_KEY = 'b'.repeat(64);
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const path = require('node:path');
const { pathToFileURL } = require('node:url');
const { openDb } = require('../src/db');
openDb(':memory:');
const telegram = require('../src/telegram');
const alerts = require('../src/health-alerts');

test('telegram client uses relay base, secret header, and never leaks token in errors', async () => {
  const calls = [];
  const fetchImpl = async (url, init) => {
    calls.push({ url, init });
    return { ok: true, status: 200, json: async () => ({ ok: true, result: { message_id: 7 } }) };
  };
  const r = await telegram.sendMessage('سلام', {
    token: 'TESTTOKEN', apiBase: 'https://relay.example/', relaySecret: 'relay-secret', fetchImpl,
  });
  assert.equal(r.ok, true);
  assert.equal(calls[0].url, 'https://relay.example/botTESTTOKEN/sendMessage');
  assert.equal(calls[0].init.headers['x-relay-secret'], 'relay-secret');
  assert.equal(JSON.parse(calls[0].init.body).chat_id, '@xnet3');

  const photo = await telegram.sendPhoto('https://example.com/x.jpg', 'کپشن', {
    token: 'TESTTOKEN', apiBase: 'https://relay.example', relaySecret: 'relay-secret', fetchImpl,
  });
  assert.equal(photo.ok, true);
  assert.match(calls[1].url, /sendPhoto$/);

  const failed = await telegram.sendMessage('x', {
    token: 'TESTTOKEN', apiBase: 'https://relay.example',
    fetchImpl: async () => { throw new Error('network https://relay.example/botTESTTOKEN/sendMessage'); },
  });
  assert.equal(failed.ok, false);
  assert.ok(!JSON.stringify(failed).includes('TESTTOKEN'));

  const skipped = await telegram.sendAdminAlert('x', { token: 'TESTTOKEN', adminChatId: '' });
  assert.equal(skipped.skipped, true);
});

test('health alerts fire only on transitions and dedupe persisted state', async () => {
  const sent = [];
  const sendAlert = async (text) => { sent.push(text); return { ok: true }; };
  const base = { guard: 'ok', pasarguard: 'ok', zero_config_paid: 0, errored_subscriptions: 5 };

  let r = await alerts.checkHealthAlerts({ snapshot: base, sendAlert });
  assert.equal(r.events.length, 0); // first run is baseline, no spam
  r = await alerts.checkHealthAlerts({ snapshot: base, sendAlert });
  assert.equal(r.events.length, 0);

  r = await alerts.checkHealthAlerts({
    snapshot: { ...base, guard: 'error', zero_config_paid: 1, errored_subscriptions: 6 },
    sendAlert,
  });
  assert.equal(r.sent, true);
  assert.equal(r.events.length, 3);
  assert.match(sent[0], /Guard/);

  r = await alerts.checkHealthAlerts({
    snapshot: { ...base, guard: 'error', zero_config_paid: 1, errored_subscriptions: 6 },
    sendAlert,
  });
  assert.equal(r.events.length, 0);
  assert.equal(sent.length, 1);

  r = await alerts.checkHealthAlerts({ snapshot: { ...base, zero_config_paid: 1, errored_subscriptions: 6 }, sendAlert });
  assert.equal(r.events.length, 1);
  assert.match(sent[1], /دوباره سالم/);
});

test('cloudflare relay rejects open proxy use and forwards bot calls', async () => {
  const workerUrl = pathToFileURL(path.join(__dirname, '..', '..', 'deploy', 'cloudflare-telegram-relay', 'worker.js'));
  const worker = (await import(workerUrl.href)).default;
  const env = { RELAY_SECRET: 'relay-secret' };
  const originalFetch = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, init) => {
    calls.push({ url, init });
    return new Response(JSON.stringify({ ok: true, result: {} }), {
      status: 200, headers: { 'content-type': 'application/json' },
    });
  };
  try {
    let res = await worker.fetch(new Request('https://relay.example/botTESTTOKEN/sendMessage', { method: 'POST', body: '{}' }), env);
    assert.equal(res.status, 401);
    res = await worker.fetch(new Request('https://relay.example/evil', {
      method: 'POST', headers: { 'x-relay-secret': 'relay-secret' }, body: '{}',
    }), env);
    assert.equal(res.status, 404);
    res = await worker.fetch(new Request('https://relay.example/botTESTTOKEN/sendMessage', {
      method: 'POST',
      headers: { 'x-relay-secret': 'relay-secret', 'content-type': 'application/json' },
      body: JSON.stringify({ chat_id: '@xnet3', text: 'hi' }),
    }), env);
    assert.equal(res.status, 200);
    assert.equal(calls.length, 1);
    assert.equal(calls[0].url, 'https://api.telegram.org/botTESTTOKEN/sendMessage');
  } finally {
    globalThis.fetch = originalFetch;
  }
});
