'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { parseLink, encodeXrayOutbound, describeLink } = require('../src/links');

const UUID = 'a3482e88-686a-4a58-8126-99c9df64b7bf';

function parse(outbound, name = 'Test') {
  return parseLink(encodeXrayOutbound(name, outbound));
}

test('flat VLESS JSON is normalized to standard Xray structure', () => {
  const parsed = parse({
    protocol: 'vless',
    settings: {
      address: 'vless.example.com',
      port: 443,
      id: UUID,
      encryption: 'none',
      flow: 'xtls-rprx-vision',
    },
    streamSettings: {
      network: 'tcp',
      security: 'tls',
    },
  }, 'Flat VLESS');

  assert.equal(parsed.address, 'vless.example.com');
  assert.equal(parsed.port, 443);
  assert.equal(parsed.outbound.settings.vnext[0].users[0].id, UUID);
  assert.equal(parsed.outbound.settings.vnext[0].users[0].encryption, 'none');
  assert.equal(parsed.outbound.settings.vnext[0].users[0].flow, 'xtls-rprx-vision');
  assert.equal(parsed.outbound.streamSettings.security, 'tls');
  assert.equal(describeLink(parsed).credential_type, 'UUID');
});

test('flat Shadowsocks JSON is normalized to standard Xray structure', () => {
  const parsed = parse({
    protocol: 'shadowsocks',
    settings: {
      address: 'ss.example.com',
      port: 8388,
      method: 'chacha20-ietf-poly1305',
      password: 'test-password',
    },
  }, 'Flat SS');

  assert.equal(parsed.address, 'ss.example.com');
  assert.equal(parsed.port, 8388);
  assert.equal(parsed.outbound.settings.servers[0].method, 'chacha20-ietf-poly1305');
  assert.equal(parsed.outbound.settings.servers[0].password, 'test-password');
  assert.equal(describeLink(parsed).credential_type, 'Password');
});

test('standard VLESS JSON remains supported', () => {
  const parsed = parse({
    protocol: 'vless',
    settings: {
      vnext: [{
        address: 'standard.example.com',
        port: 443,
        users: [{ id: UUID, encryption: 'none' }],
      }],
    },
  });

  assert.equal(parsed.address, 'standard.example.com');
  assert.equal(parsed.outbound.settings.vnext[0].users[0].id, UUID);
});

test('standard Shadowsocks JSON remains supported', () => {
  const parsed = parse({
    protocol: 'shadowsocks',
    settings: {
      servers: [{
        address: 'standard.example.com',
        port: 8388,
        method: 'chacha20-ietf-poly1305',
        password: 'standard-password',
      }],
    },
  });

  assert.equal(parsed.address, 'standard.example.com');
  assert.equal(parsed.outbound.settings.servers[0].password, 'standard-password');
});

test('invalid flat VLESS and Shadowsocks credentials are rejected', () => {
  assert.throws(() => parse({
    protocol: 'vless',
    settings: {
      address: 'bad.example.com',
      port: 443,
      id: 'invalid-uuid',
    },
  }));

  assert.throws(() => parse({
    protocol: 'shadowsocks',
    settings: {
      address: 'bad.example.com',
      port: 8388,
      method: 'unsupported-method',
      password: 'password',
    },
  }));
});
