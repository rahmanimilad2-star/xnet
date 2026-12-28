'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const settings = require('../src/settings');

test('subscription refresh defaults remain enabled and TLS verification stays strict by default', () => {
  assert.equal(settings.DEFAULTS.sync_enabled, true);
  assert.equal(settings.DEFAULTS.subscription_allow_insecure_tls, false);
  assert.equal(Object.hasOwn(settings.DEFAULTS, 'stats_sync_enabled'), false);
});
