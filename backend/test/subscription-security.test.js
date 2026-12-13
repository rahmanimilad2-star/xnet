'use strict';
process.env.NODE_ENV = 'test';
process.env.ENV_FILE = '/nonexistent';
const test = require('node:test');
const assert = require('node:assert/strict');
const { isPublicAddress, resolveSubscriptionHost } = require('../src/subscriptions');

test('subscription fetch blocks private, loopback, link-local and reserved IPs', async () => {
  for (const ip of ['127.0.0.1', '10.0.0.8', '172.16.0.1', '192.168.1.1', '169.254.169.254', '224.0.0.1', '::1', 'fc00::1', 'fe80::1', '2001:db8::1']) {
    assert.equal(isPublicAddress(ip), false, ip);
  }
  assert.equal(isPublicAddress('8.8.8.8'), true);
  assert.equal(isPublicAddress('2606:4700:4700::1111'), true);
  await assert.rejects(resolveSubscriptionHost('127.0.0.1', { allowPrivate: false }), /خصوصی|رزروشده/);
});

test('subscription host resolution returns a pinned public IP for DNS names', async () => {
  const result = await resolveSubscriptionHost('localhost', { allowPrivate: true });
  assert.ok(['127.0.0.1', '::1'].includes(result.address));
});
