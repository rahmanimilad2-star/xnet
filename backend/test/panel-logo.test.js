'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const pub = path.join(__dirname, '..', 'public');

test('panel uses current hexagon logo in header, login, favicon and PWA', () => {
  const html = fs.readFileSync(path.join(pub, 'index.html'), 'utf8');
  const manifest = JSON.parse(fs.readFileSync(path.join(pub, 'manifest.json'), 'utf8'));
  const svg = fs.readFileSync(path.join(pub, 'icon.svg'), 'utf8');
  const sw = fs.readFileSync(path.join(pub, 'sw.js'), 'utf8');
  const png = fs.readFileSync(path.join(pub, 'logo.png'));

  assert.equal((html.match(/src="\/logo\.png\?v=4\.2\.5"/g) || []).length, 2);
  assert.match(html, /rel="icon" type="image\/svg\+xml" href="\/icon\.svg\?v=4\.2\.5"/);
  assert.match(html, /rel="apple-touch-icon"[^>]+href="\/logo\.png\?v=4\.2\.5"/);
  assert.doesNotMatch(html, /href="\/logo\.png"/);
  assert.equal(manifest.theme_color, '#181d26');
  assert.equal(manifest.background_color, '#181d26');
  assert.deepEqual(manifest.icons.map((i) => i.src), ['/logo.png?v=4.2.5', '/icon.svg?v=4.2.5']);
  assert.match(svg, /<polygon[^>]+fill="#0b2350"[^>]+stroke="#25bdf2"/);
  assert.match(svg, /stroke="#f5faff"/);
  assert.match(sw, /xnet-panel-v4\.2\.5/);
  assert.deepEqual([...png.subarray(0, 8)], [137, 80, 78, 71, 13, 10, 26, 10]);
  assert.equal(png.readUInt32BE(16), 512);
  assert.equal(png.readUInt32BE(20), 512);
});
