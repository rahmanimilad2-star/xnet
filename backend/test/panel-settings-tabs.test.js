'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const app = fs.readFileSync(path.join(__dirname, '..', 'public', 'app.js'), 'utf8');
const css = fs.readFileSync(path.join(__dirname, '..', 'public', 'style.css'), 'utf8');

const panels = [
  'runtime-settings-form',
  'subscription-settings-form',
  'sync-settings-form',
  'system-settings-form',
  'purchase-settings-form',
  'app-update-settings-form',
  'pw-form',
];

test('settings menu opens exactly one section at a time', () => {
  for (const id of panels) {
    assert.match(app, new RegExp(`data-settings-tab="${id}"`));
    assert.match(app, new RegExp(`id="${id}" role="tabpanel" data-settings-panel`));
  }
  assert.match(app, /panel\.hidden = panel\.id !== id/);
  assert.match(app, /showSettingsPanel\(button\.dataset\.settingsTab\)/);
  assert.doesNotMatch(app, /data-settings-jump/);
});

test('only the first settings section is visible initially', () => {
  assert.match(app, /id="runtime-settings-form" role="tabpanel" data-settings-panel>/);
  for (const id of panels.slice(1)) {
    assert.match(app, new RegExp(`id="${id}" role="tabpanel" data-settings-panel hidden>`));
  }
});

test('settings save actions and integrations are preserved', () => {
  assert.match(app, /id="save-settings"/);
  assert.match(app, /id="save-purchase-plans"/);
  assert.match(app, /data-open-page="pasarguard"/);
  assert.match(app, /data-open-page="guard"/);
  assert.match(app, /data-open-page="monitoring"/);
  assert.match(css, /\.settings-menu-item\.is-active/);
  assert.match(css, /@media\(max-width:680px\)/);
});
