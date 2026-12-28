'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { parseLink, encodeXrayOutbound, describeLink } = require('../src/links');

const key = Buffer.alloc(32, 7).toString('base64');

function makeOutbound(overrides = {}) {
  return {
    tag: 'proxy',
    protocol: 'wireguard',
    settings: {
      secretKey: key,
      address: ['10.10.0.2/32', 'fd00::2/128'],
      peers: [{
        endpoint: 'wg.example.com:2408',
        publicKey: key,
        preSharedKey: key,
        keepAlive: 25,
        allowedIPs: ['0.0.0.0/0', '::/0'],
      }],
      mtu: 1420,
      reserved: [0, 0, 0],
      remoteDNS: ['1.1.1.1'],
    },
    ...overrides,
  };
}

function parseOutbound(outbound) {
  return parseLink(encodeXrayOutbound('WG test', outbound));
}

test('accepts a valid Xray WireGuard outbound and preserves its settings', () => {
  const outbound = makeOutbound();
  const parsed = parseOutbound(outbound);

  assert.equal(parsed.protocol, 'wireguard');
  assert.equal(parsed.name, 'WG test');
  assert.equal(parsed.address, 'wg.example.com');
  assert.equal(parsed.port, 2408);
  assert.equal(parsed.outbound.tag, 'proxy');
  assert.deepEqual(parsed.outbound.settings, outbound.settings);
});

test('supports IPv6 WireGuard endpoints', () => {
  const outbound = makeOutbound();
  outbound.settings.peers[0].endpoint = '[2001:db8::1]:51820';

  const parsed = parseOutbound(outbound);
  assert.equal(parsed.address, '2001:db8::1');
  assert.equal(parsed.port, 51820);
});

test('does not expose WireGuard keys in admin preview', () => {
  const parsed = parseOutbound(makeOutbound());
  const summary = describeLink(parsed);

  assert.equal(summary.credential_type, 'Private key');
  assert.equal(summary.credential, '••••••••');
  assert.ok(!JSON.stringify(summary).includes(key));
});

test('rejects WireGuard without a private key', () => {
  const outbound = makeOutbound();
  delete outbound.settings.secretKey;

  assert.throws(() => parseOutbound(outbound), /کلید خصوصی/);
});

test('rejects invalid WireGuard peer endpoint', () => {
  const outbound = makeOutbound();
  outbound.settings.peers[0].endpoint = 'wg.example.com:70000';

  assert.throws(() => parseOutbound(outbound), /endpoint/);
});

test('rejects invalid WireGuard allowed IP prefix', () => {
  const outbound = makeOutbound();
  outbound.settings.peers[0].allowedIPs = ['10.0.0.0/99'];

  assert.throws(() => parseOutbound(outbound), /allowedIPs/);
});

test('rejects malformed WireGuard reserved bytes', () => {
  const outbound = makeOutbound();
  outbound.settings.reserved = [0, 0];

  assert.throws(() => parseOutbound(outbound), /reserved/);
});
