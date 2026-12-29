'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'xnet-app-update-'));
process.env.DB_PATH = path.join(tmp, 'data.db');
process.env.JWT_SECRET = 'test-secret-test-secret-test-secret-123456';
process.env.ADMIN_USERNAME = 'admin';
process.env.ADMIN_PASSWORD = 'admin-password-123';

const { openDb } = require('../src/db');
openDb(':memory:');
const settings = require('../src/settings');

test('app update metadata validates version, HTTPS APK URLs and SHA-256', () => {
  const sha = 'a'.repeat(64);
  const out = settings.update({
    app_latest_version: '4.3.2',
    app_latest_version_code: 98,
    app_update_universal_url: 'https://example.com/XNET-Stable-4.3.2.apk',
    app_update_lite_url: 'https://example.com/XNET-Lite-arm64-4.3.2.apk?download=1',
    app_update_universal_sha256: sha.toUpperCase(),
    app_update_lite_sha256: sha,
    app_update_universal_size_bytes: 123,
    app_update_lite_size_bytes: 45,
    app_update_notes: 'بهبود سرعت',
  });
  assert.equal(out.settings.app_latest_version, '4.3.2');
  assert.equal(out.settings.app_latest_version_code, 98);
  assert.equal(out.settings.app_update_universal_sha256, sha);
  assert.throws(() => settings.update({ app_latest_version: '4.3' }), /سه‌بخشی/);
  assert.throws(() => settings.update({ app_update_lite_url: 'http://example.com/app.apk' }), /HTTPS/);
  assert.throws(() => settings.update({ app_update_lite_url: 'https://t.me/xnet3' }), /APK/);
  assert.throws(() => settings.update({ app_update_lite_sha256: 'xyz' }), /SHA-256/);
});
