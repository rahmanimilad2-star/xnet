process.env.JWT_SECRET = 'test_secret_'.padEnd(64, 'x');
process.env.DATA_ENC_KEY = 'a'.repeat(64);
process.env.STATS_INTERVAL_SECONDS = '0';
process.env.LOGIN_MAX_ATTEMPTS = '5';
process.env.ENV_FILE = '/nonexistent';

const test = require('node:test');
const assert = require('node:assert/strict');
const { openDb, getDb } = require('../src/db');
openDb(':memory:');

const sec = require('../src/security');
const { createServer } = require('../src/app');

let server;
let base;
let adminCookie;
let user1Id;
let user2Id;
let user1Token;
let user2Token;
let publicId;
let targetedId;
let disabledId;

async function call(method, path, { body, cookie, token } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (cookie) {
    headers.Cookie = cookie;
    headers['X-Requested-With'] = 'panel';
  }
  if (token) headers.Authorization = `Bearer ${token}`;

  const response = await fetch(`${base}${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });

  const raw = await response.text();
  let parsed;
  try {
    parsed = JSON.parse(raw);
  } catch {
    parsed = raw;
  }
  return { status: response.status, body: parsed, headers: response.headers };
}

function insertUser(username) {
  const now = Date.now();
  const result = getDb().prepare(`
    INSERT INTO users(username,password_hash,created_at,updated_at)
    VALUES (?,?,?,?)
  `).run(username, sec.hashPassword('testpass123'), now, now);
  return Number(result.lastInsertRowid);
}

async function loginUser(username) {
  const result = await call('POST', '/api/v1/auth/login', {
    body: { username, password: 'testpass123' },
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));
  assert.ok(result.body.token);
  return result.body.token;
}

test.before(async () => {
  const now = Date.now();
  getDb().prepare(`
    INSERT INTO admins(username,password_hash,created_at)
    VALUES (?,?,?)
  `).run('announcement_admin', sec.hashPassword('adminpass123'), now);

  user1Id = insertUser('announcement_user1');
  user2Id = insertUser('announcement_user2');

  server = createServer();
  await new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  base = `http://127.0.0.1:${server.address().port}`;

  const adminLogin = await call('POST', '/api/admin/login', {
    body: { username: 'announcement_admin', password: 'adminpass123' },
  });
  assert.equal(adminLogin.status, 200, JSON.stringify(adminLogin.body));
  const setCookie = adminLogin.headers.get('set-cookie');
  assert.ok(setCookie, 'Admin login should set a cookie');
  adminCookie = setCookie.split(';')[0];

  user1Token = await loginUser('announcement_user1');
  user2Token = await loginUser('announcement_user2');
});

test.after(async () => {
  if (server) {
    await new Promise(resolve => server.close(resolve));
  }
});

test('announcement endpoints require authentication', async () => {
  assert.equal((await call('GET', '/api/v1/announcements')).status, 401);
  assert.equal((await call('GET', '/api/admin/announcements')).status, 401);
});

test('admin can create global, targeted, and disabled announcements', async () => {
  let result = await call('POST', '/api/admin/announcements', {
    cookie: adminCookie,
    body: {
      title: 'Public notice',
      body: 'Visible to both users',
      scope: 'all',
      enabled: true,
      user_ids: [],
    },
  });
  assert.equal(result.status, 201, JSON.stringify(result.body));
  publicId = result.body.id;

  result = await call('POST', '/api/admin/announcements', {
    cookie: adminCookie,
    body: {
      title: 'Private notice',
      body: 'Visible only to user one',
      scope: 'users',
      enabled: true,
      user_ids: [user1Id],
    },
  });
  assert.equal(result.status, 201, JSON.stringify(result.body));
  targetedId = result.body.id;

  result = await call('POST', '/api/admin/announcements', {
    cookie: adminCookie,
    body: {
      title: 'Disabled notice',
      body: 'Must not be returned',
      scope: 'all',
      enabled: false,
      user_ids: [],
    },
  });
  assert.equal(result.status, 201, JSON.stringify(result.body));
  disabledId = result.body.id;
});

test('users receive only enabled announcements addressed to them', async () => {
  let result = await call('GET', '/api/v1/announcements', { token: user1Token });
  assert.equal(result.status, 200, JSON.stringify(result.body));
  let items = result.body.announcements;
  assert.ok(items.some(a => a.id === publicId));
  assert.ok(items.some(a => a.id === targetedId));
  assert.ok(!items.some(a => a.id === disabledId));

  result = await call('GET', '/api/v1/announcements', { token: user2Token });
  assert.equal(result.status, 200, JSON.stringify(result.body));
  items = result.body.announcements;
  assert.ok(items.some(a => a.id === publicId));
  assert.ok(!items.some(a => a.id === targetedId));
  assert.ok(!items.some(a => a.id === disabledId));
});

test('admin list includes targeted user IDs as an array', async () => {
  const result = await call('GET', '/api/admin/announcements', {
    cookie: adminCookie,
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));
  const item = result.body.announcements.find(a => a.id === targetedId);
  assert.ok(item);
  assert.deepEqual(item.user_ids, [user1Id]);
});

test('targeted announcements require at least one valid user', async () => {
  let result = await call('POST', '/api/admin/announcements', {
    cookie: adminCookie,
    body: {
      title: 'Invalid empty target',
      body: 'Should fail',
      scope: 'users',
      enabled: true,
      user_ids: [],
    },
  });
  assert.equal(result.status, 400);

  result = await call('POST', '/api/admin/announcements', {
    cookie: adminCookie,
    body: {
      title: 'Invalid user target',
      body: 'Should fail',
      scope: 'users',
      enabled: true,
      user_ids: [999999999],
    },
  });
  assert.equal(result.status, 400);
});

test('admin can update, disable, re-enable, and delete an announcement', async () => {
  let result = await call('PUT', `/api/admin/announcements/${targetedId}`, {
    cookie: adminCookie,
    body: { title: 'Updated private notice' },
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));

  result = await call('GET', '/api/v1/announcements', { token: user1Token });
  assert.ok(result.body.announcements.some(
    a => a.id === targetedId && a.title === 'Updated private notice'
  ));

  result = await call('PUT', `/api/admin/announcements/${targetedId}`, {
    cookie: adminCookie,
    body: { enabled: false },
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));

  result = await call('GET', '/api/v1/announcements', { token: user1Token });
  assert.ok(!result.body.announcements.some(a => a.id === targetedId));

  result = await call('PUT', `/api/admin/announcements/${targetedId}`, {
    cookie: adminCookie,
    body: { enabled: true },
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));

  result = await call('GET', '/api/v1/announcements', { token: user1Token });
  assert.ok(result.body.announcements.some(a => a.id === targetedId));

  result = await call('DELETE', `/api/admin/announcements/${targetedId}`, {
    cookie: adminCookie,
  });
  assert.equal(result.status, 200, JSON.stringify(result.body));

  result = await call('GET', '/api/v1/announcements', { token: user1Token });
  assert.ok(!result.body.announcements.some(a => a.id === targetedId));
});
