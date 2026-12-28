'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const appJs = fs.readFileSync(path.join(__dirname, '..', 'public', 'app.js'), 'utf8');
const indexHtml = fs.readFileSync(path.join(__dirname, '..', 'public', 'index.html'), 'utf8');

test('every sidebar menu page resolves to a real page or alias', () => {
  const menuPages = [...indexHtml.matchAll(/data-page="([^"]+)"/g)].map((m) => m[1]);
  assert.ok(menuPages.length > 0);
  const definedPages = new Set([
    ...[...appJs.matchAll(/pages\.([a-z-]+)\s*=/g)].map((m) => m[1]),
    ...[...appJs.matchAll(/pages\['([a-z-]+)'\]\s*=/g)].map((m) => m[1]),
  ]);
  const aliases = {};
  const aliasBlock = appJs.match(/PAGE_ALIASES\s*=\s*\{([^}]*)\}/);
  if (aliasBlock) {
    for (const m of aliasBlock[1].matchAll(/([a-z-]+)\s*:\s*'([a-z-]+)'/g)) aliases[m[1]] = m[2];
  }
  for (const p of menuPages) {
    const target = aliases[p] || p;
    assert.ok(definedPages.has(target), `menu page "${p}" -> "${target}" has no page implementation`);
  }
  // «سرورها» must open the servers (VPS monitoring) page, not fall back to dashboard.
  assert.equal(aliases.servers, 'monitoring');
});

test('header server-status badge is updated from monitoring API', () => {
  assert.match(indexHtml, /id="sys-status"/);
  assert.match(appJs, /refreshSysStatus/);
  assert.match(appJs, /\/api\/admin\/monitoring\/servers/);
  assert.match(appJs, /\$\('#sys-status'\)/);
});
