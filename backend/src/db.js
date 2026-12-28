'use strict';
const { DatabaseSync } = require('node:sqlite');
const fs = require('node:fs');
const path = require('node:path');

const SCHEMA = `
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS schema_version (version INTEGER NOT NULL);

CREATE TABLE IF NOT EXISTS admins (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  username      TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_hash TEXT NOT NULL,
  token_version INTEGER NOT NULL DEFAULT 0,
  created_at    INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS groups (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  name       TEXT NOT NULL UNIQUE,
  created_at INTEGER NOT NULL
);

-- Legacy server records retained only for historical database compatibility.
CREATE TABLE IF NOT EXISTS servers (
  id               INTEGER PRIMARY KEY AUTOINCREMENT,
  name             TEXT NOT NULL,
  country          TEXT NOT NULL DEFAULT '',
  xui_url          TEXT NOT NULL DEFAULT '',   -- legacy field; scrubbed by migration v13
  xui_username     TEXT NOT NULL DEFAULT '',
  xui_password_enc TEXT NOT NULL DEFAULT '',   -- legacy encrypted field; scrubbed by migration v13
  enabled          INTEGER NOT NULL DEFAULT 1,
  last_sync_at     INTEGER,
  last_sync_error  TEXT,
  created_at       INTEGER NOT NULL,
  updated_at       INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS users (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  username        TEXT NOT NULL UNIQUE COLLATE NOCASE,
  password_hash   TEXT NOT NULL,
  status          TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active','blocked')),
  quota_bytes     INTEGER NOT NULL DEFAULT 0,      -- 0 = نامحدود
  expires_at      INTEGER,                         -- epoch ms, NULL = بدون انقضا
  xui_email       TEXT,                            -- legacy field; cleared by migration v13
  group_id        INTEGER REFERENCES groups(id) ON DELETE SET NULL,
  note            TEXT NOT NULL DEFAULT '',
  token_version   INTEGER NOT NULL DEFAULT 0,
  last_login_at   INTEGER,
  last_connect_at INTEGER,
  last_seen_at    INTEGER,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_users_group ON users(group_id);

-- Legacy per-server traffic snapshots retained for historical compatibility.
CREATE TABLE IF NOT EXISTS user_server_usage (
  user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  server_id   INTEGER NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
  up_bytes    INTEGER NOT NULL DEFAULT 0,
  down_bytes  INTEGER NOT NULL DEFAULT 0,
  -- مقدار پایه هنگام ریست مصرف (مصرف موثر = خام - پایه)
  base_up     INTEGER NOT NULL DEFAULT 0,
  base_down   INTEGER NOT NULL DEFAULT 0,
  disabled_on_xui INTEGER NOT NULL DEFAULT 0, -- legacy compatibility field
  updated_at  INTEGER NOT NULL,
  PRIMARY KEY (user_id, server_id)
);

CREATE TABLE IF NOT EXISTS configs (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  name       TEXT NOT NULL,
  country    TEXT NOT NULL DEFAULT '',
  link       TEXT NOT NULL,
  protocol   TEXT NOT NULL,
  enabled    INTEGER NOT NULL DEFAULT 1,
  priority   INTEGER NOT NULL DEFAULT 100,   -- عدد کمتر = اولویت بالاتر
  scope      TEXT NOT NULL DEFAULT 'users' CHECK (scope IN ('all','groups','users')),
  server_id  INTEGER REFERENCES servers(id) ON DELETE SET NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_configs_enabled_priority
  ON configs(enabled, priority, id);

CREATE TABLE IF NOT EXISTS config_users (
  config_id INTEGER NOT NULL REFERENCES configs(id) ON DELETE CASCADE,
  user_id   INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  PRIMARY KEY (config_id, user_id)
);
CREATE TABLE IF NOT EXISTS config_groups (
  config_id INTEGER NOT NULL REFERENCES configs(id) ON DELETE CASCADE,
  group_id  INTEGER NOT NULL REFERENCES groups(id) ON DELETE CASCADE,
  PRIMARY KEY (config_id, group_id)
);

-- Legacy client records retained so historical traffic remains available.
CREATE TABLE IF NOT EXISTS user_clients (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  server_id   INTEGER NOT NULL REFERENCES servers(id) ON DELETE CASCADE,
  inbound_id  INTEGER NOT NULL,
  protocol    TEXT NOT NULL,
  email       TEXT NOT NULL,          -- legacy client identifier
  client_key  TEXT NOT NULL,          -- uuid (vless/vmess) یا password (trojan/ss)
  config_id   INTEGER REFERENCES configs(id) ON DELETE SET NULL,
  up_bytes    INTEGER NOT NULL DEFAULT 0,
  down_bytes  INTEGER NOT NULL DEFAULT 0,
  base_up     INTEGER NOT NULL DEFAULT 0,
  base_down   INTEGER NOT NULL DEFAULT 0,
  rate_up     INTEGER NOT NULL DEFAULT 0,   -- بایت بر ثانیه (از اختلاف دو همگام‌سازی)
  rate_down   INTEGER NOT NULL DEFAULT 0,
  enabled_on_xui INTEGER NOT NULL DEFAULT 1, -- legacy compatibility field
  last_error  TEXT,
  synced_at   INTEGER,
  created_at  INTEGER NOT NULL,
  UNIQUE (server_id, email)
);
CREATE INDEX IF NOT EXISTS idx_user_clients_user ON user_clients(user_id);

-- External subscription URLs are sources of config links; no panel provisioning is involved.
CREATE TABLE IF NOT EXISTS subscriptions (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  name         TEXT NOT NULL,
  url          TEXT NOT NULL,
  country      TEXT NOT NULL DEFAULT '',
  priority     INTEGER NOT NULL DEFAULT 100,
  scope        TEXT NOT NULL DEFAULT 'users' CHECK (scope IN ('all','groups','users')),
  user_ids     TEXT NOT NULL DEFAULT '[]',
  group_ids    TEXT NOT NULL DEFAULT '[]',
  enabled      INTEGER NOT NULL DEFAULT 1,
  last_fetch_at INTEGER,
  last_error   TEXT,
  last_count   INTEGER NOT NULL DEFAULT 0,
  created_at   INTEGER NOT NULL,
  updated_at   INTEGER NOT NULL
);

-- One active app session per user (single device). Only a SHA-256 of the session id is stored.
CREATE TABLE IF NOT EXISTS user_sessions (
  user_id       INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  sid_hash      TEXT NOT NULL,
  token_version INTEGER NOT NULL,
  created_at    INTEGER NOT NULL,
  expires_at    INTEGER NOT NULL,
  last_seen_at  INTEGER,
  ip            TEXT,
  user_agent    TEXT
);

CREATE TABLE IF NOT EXISTS audit_logs (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  actor      TEXT NOT NULL,
  action     TEXT NOT NULL,
  target     TEXT,
  details    TEXT,
  ip         TEXT,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_time ON audit_logs(created_at);
`;

// Legacy v2 schema migration retained for upgrades from old database versions.
function migrate(d) {
  const schemaVersion = Number(d.prepare('SELECT version FROM schema_version').get()?.version || 1);
  const cols = (t) => d.prepare(`PRAGMA table_info(${t})`).all().map((c) => c.name);
  const sc = cols('servers');
  if (!sc.includes('public_host')) d.exec("ALTER TABLE servers ADD COLUMN public_host TEXT NOT NULL DEFAULT ''");
  if (!sc.includes('provision_inbounds')) d.exec("ALTER TABLE servers ADD COLUMN provision_inbounds TEXT NOT NULL DEFAULT '[]'");
  const cc = cols('configs');
  if (!cc.includes('subscription_id')) d.exec('ALTER TABLE configs ADD COLUMN subscription_id INTEGER REFERENCES subscriptions(id) ON DELETE CASCADE');
  // Historical config source values: manual, subscription, or legacy xui.
  if (!cc.includes('source')) {
    d.exec("ALTER TABLE configs ADD COLUMN source TEXT NOT NULL DEFAULT 'manual'");
    d.exec("UPDATE configs SET source='subscription' WHERE subscription_id IS NOT NULL");
    d.exec("UPDATE configs SET source='xui' WHERE id IN (SELECT config_id FROM user_clients WHERE config_id IS NOT NULL)");
  }
  const uc = cols('users');
  if (!uc.includes('provision_error')) d.exec('ALTER TABLE users ADD COLUMN provision_error TEXT');
  if (!uc.includes('account_type')) d.exec("ALTER TABLE users ADD COLUMN account_type TEXT NOT NULL DEFAULT 'paid' CHECK (account_type IN ('free','paid'))");
  d.prepare('UPDATE schema_version SET version = 4 WHERE version < 4').run();
  // v5: user_sessions (created by SCHEMA above, CREATE TABLE IF NOT EXISTS)
  d.prepare('UPDATE schema_version SET version = 5 WHERE version < 5').run();

  // v6: runtime-editable admin settings
  d.exec(`
    CREATE TABLE IF NOT EXISTS settings (
      key        TEXT PRIMARY KEY,
      value      TEXT NOT NULL,
      updated_at INTEGER NOT NULL
    )
  `);
  d.prepare('UPDATE schema_version SET version = 6 WHERE version < 6').run();
  // Private subscription traffic headers, separate from legacy account traffic (no double counting).
  d.exec(`CREATE TABLE IF NOT EXISTS subscription_userinfo (
    subscription_id INTEGER PRIMARY KEY REFERENCES subscriptions(id) ON DELETE CASCADE,
    user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    upload_bytes INTEGER NOT NULL,
    download_bytes INTEGER NOT NULL,
    total_bytes INTEGER NOT NULL,
    expire_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
  )`);
  d.prepare('UPDATE schema_version SET version = 7 WHERE version < 7').run();

  // v8: explicit PasarGuard mappings and read-only usage cache.
  d.exec(`
    CREATE TABLE IF NOT EXISTS pasarguard_settings (
      id INTEGER PRIMARY KEY CHECK (id = 1),
      base_url TEXT NOT NULL,
      api_key_enc TEXT NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS pasarguard_mappings (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      pasarguard_user_id TEXT NOT NULL UNIQUE,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS pasarguard_usage (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      pasarguard_user_id TEXT NOT NULL,
      status TEXT,
      data_limit_bytes INTEGER,
      used_traffic_bytes INTEGER NOT NULL,
      expire_at INTEGER,
      synced_at INTEGER NOT NULL
    );
  `);
  d.prepare('UPDATE schema_version SET version = 8 WHERE version < 8').run();
  // v9: announcements and per-user targeting.
  d.exec(`
    CREATE TABLE IF NOT EXISTS announcements (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      title TEXT NOT NULL,
      body TEXT NOT NULL,
      scope TEXT NOT NULL DEFAULT 'all' CHECK(scope IN ('all','users')),
      enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );
    CREATE TABLE IF NOT EXISTS announcement_users (
      announcement_id INTEGER NOT NULL REFERENCES announcements(id) ON DELETE CASCADE,
      user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
      PRIMARY KEY (announcement_id,user_id)
    );
    CREATE INDEX IF NOT EXISTS idx_announcement_users_user ON announcement_users(user_id,announcement_id);
    CREATE INDEX IF NOT EXISTS idx_announcements_enabled_updated ON announcements(enabled,updated_at DESC);
  `);
  d.prepare('UPDATE schema_version SET version = 9 WHERE version < 9').run();
  // v10: independent Guard integration, manual mappings and read-only usage cache.
  d.exec(`
    CREATE TABLE IF NOT EXISTS guard_settings (
      id INTEGER PRIMARY KEY CHECK (id = 1),
      base_url TEXT NOT NULL,
      api_key_enc TEXT NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS guard_mappings (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      guard_subscription_id INTEGER NOT NULL UNIQUE,
      guard_username TEXT NOT NULL,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS guard_usage (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      guard_subscription_id INTEGER NOT NULL,
      enabled INTEGER NOT NULL,
      activated INTEGER NOT NULL,
      total_usage_raw INTEGER,
      limit_usage_raw INTEGER,
      limit_expire_raw INTEGER,
      expired_at TEXT,
      last_online_at TEXT,
      traffic_usage_raw INTEGER,
      points_json TEXT NOT NULL DEFAULT '[]',
      synced_at INTEGER NOT NULL
    );

    CREATE INDEX IF NOT EXISTS idx_guard_mappings_subscription
      ON guard_mappings(guard_subscription_id);
  `);
  d.prepare('UPDATE schema_version SET version = 10 WHERE version < 10').run();

  // v11: independent VPS monitoring.
  d.exec(`
    CREATE TABLE IF NOT EXISTS monitoring_servers (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL,
      host TEXT NOT NULL,
      category TEXT NOT NULL DEFAULT 'other',
      description TEXT NOT NULL DEFAULT '',
      token_hash TEXT NOT NULL UNIQUE,
      enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
      cpu_alert REAL NOT NULL DEFAULT 90,
      ram_alert REAL NOT NULL DEFAULT 90,
      disk_alert REAL NOT NULL DEFAULT 90,
      offline_after_seconds INTEGER NOT NULL DEFAULT 90,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL,
      last_seen_at INTEGER,
      last_ip TEXT
    );

    CREATE TABLE IF NOT EXISTS monitoring_latest (
      server_id INTEGER PRIMARY KEY REFERENCES monitoring_servers(id) ON DELETE CASCADE,
      collected_at INTEGER NOT NULL,
      data_json TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS monitoring_metrics (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      server_id INTEGER NOT NULL REFERENCES monitoring_servers(id) ON DELETE CASCADE,
      collected_at INTEGER NOT NULL,
      data_json TEXT NOT NULL,
      UNIQUE(server_id, collected_at)
    );

    CREATE INDEX IF NOT EXISTS idx_monitoring_metrics_server_time
      ON monitoring_metrics(server_id, collected_at DESC);

    CREATE INDEX IF NOT EXISTS idx_monitoring_servers_enabled
      ON monitoring_servers(enabled);
  `);
  d.prepare('UPDATE schema_version SET version = 11 WHERE version < 11').run();

  // v12: distinguish invalid subscription links from actual fetch errors.
  const subCols = cols('subscriptions');
  if (!subCols.includes('last_invalid_count')) {
    d.exec('ALTER TABLE subscriptions ADD COLUMN last_invalid_count INTEGER NOT NULL DEFAULT 0');
  }
  d.exec(`UPDATE subscriptions
    SET last_invalid_count = CAST(substr(last_error, 1, instr(last_error, ' ') - 1) AS INTEGER),
        last_error = NULL
    WHERE last_error GLOB '[0-9]* لینک نامعتبر رد شد'`);
  d.prepare('UPDATE schema_version SET version = 12 WHERE version < 12').run();

  // v13: remove the 3X-UI integration without destroying historical traffic or config records.
  // Legacy tables/columns remain inert so foreign keys and previously recorded usage stay intact.
  d.exec(`UPDATE servers SET xui_url='', xui_username='', xui_password_enc='', enabled=0,
          last_sync_at=NULL, last_sync_error=NULL, provision_inbounds='[]'`);
  d.exec(`UPDATE users SET xui_email=NULL, provision_error=NULL`);
  d.exec(`UPDATE configs SET source='legacy' WHERE source='xui'`);
  d.prepare(`INSERT OR IGNORE INTO settings(key,value,updated_at)
    SELECT 'subscription_allow_insecure_tls', value, ? FROM settings WHERE key='xui_allow_insecure_tls'`).run(Date.now());
  d.exec(`DELETE FROM settings WHERE key IN ('enforce_on_xui','xui_allow_insecure_tls','stats_sync_enabled')`);
  d.prepare('UPDATE schema_version SET version = 13 WHERE version < 13').run();

  // v14: capacity-limited Free Access pool and per-user assignments.
  // Existing configs/users are retained; this migration only adds metadata tables.
  d.exec(`
    CREATE TABLE IF NOT EXISTS free_access_configs (
      config_id INTEGER PRIMARY KEY REFERENCES configs(id) ON DELETE CASCADE,
      capacity INTEGER NOT NULL DEFAULT 1 CHECK(capacity > 0),
      enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
      created_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS free_access_assignments (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      config_id INTEGER NOT NULL REFERENCES configs(id) ON DELETE CASCADE,
      assigned_at INTEGER NOT NULL,
      expires_at INTEGER NOT NULL
    );

    CREATE INDEX IF NOT EXISTS idx_free_access_assignments_config
      ON free_access_assignments(config_id, assigned_at);
  `);
  d.prepare('UPDATE schema_version SET version = 14 WHERE version < 14').run();

  // v15: standalone Free Access links, isolated from the paid/manual configs table.
  // Assignments retain a snapshot so removing a pool entry never breaks existing users.
  d.exec(`
    CREATE TABLE IF NOT EXISTS free_access_pool_configs (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL,
      country TEXT NOT NULL DEFAULT '',
      link TEXT NOT NULL,
      protocol TEXT NOT NULL,
      capacity INTEGER NOT NULL DEFAULT 1 CHECK(capacity > 0),
      enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
      legacy_config_id INTEGER UNIQUE,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS free_access_pool_assignments (
      user_id INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
      pool_config_id INTEGER NOT NULL,
      config_name TEXT NOT NULL,
      country TEXT NOT NULL DEFAULT '',
      link TEXT NOT NULL,
      protocol TEXT NOT NULL,
      assigned_at INTEGER NOT NULL,
      expires_at INTEGER NOT NULL
    );

    CREATE INDEX IF NOT EXISTS idx_free_access_pool_assignments_pool
      ON free_access_pool_assignments(pool_config_id, expires_at);
  `);

  // Preserve any v14 pool entries exactly once; do not resurrect entries removed from v15.
  if (schemaVersion < 15) {
    d.exec(`
      INSERT OR IGNORE INTO free_access_pool_configs
        (name,country,link,protocol,capacity,enabled,legacy_config_id,created_at,updated_at)
      SELECT c.name,c.country,c.link,c.protocol,fac.capacity,
        CASE WHEN fac.enabled=1 AND c.enabled=1 THEN 1 ELSE 0 END,
        c.id,fac.created_at,fac.created_at
      FROM free_access_configs fac
      JOIN configs c ON c.id=fac.config_id;
    `);
  }
  d.prepare('UPDATE schema_version SET version = 15 WHERE version < 15').run();

  // v16: subscription sources for the independent free pool.
  d.exec(`
    CREATE TABLE IF NOT EXISTS free_access_sources (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      name TEXT NOT NULL,
      url TEXT NOT NULL,
      enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN (0,1)),
      last_sync_at INTEGER,
      last_success_at INTEGER,
      last_error TEXT,
      config_count INTEGER NOT NULL DEFAULT 0,
      created_at INTEGER NOT NULL,
      updated_at INTEGER NOT NULL
    );
    CREATE UNIQUE INDEX IF NOT EXISTS idx_free_access_sources_url ON free_access_sources(url);
  `);
  const poolCols = cols('free_access_pool_configs');
  if (!poolCols.includes('source_id')) d.exec('ALTER TABLE free_access_pool_configs ADD COLUMN source_id INTEGER');
  if (!poolCols.includes('source_key')) d.exec('ALTER TABLE free_access_pool_configs ADD COLUMN source_key TEXT');
  d.exec('CREATE UNIQUE INDEX IF NOT EXISTS idx_free_access_pool_source_key ON free_access_pool_configs(source_id,source_key) WHERE source_id IS NOT NULL');
  d.prepare('UPDATE schema_version SET version = 16 WHERE version < 16').run();

  // v17: permanently separate Free Access accounts from paid accounts.
  // Historical assignments identify Free users, including expired assignments.
  d.exec(`
    UPDATE users
    SET account_type='free'
    WHERE EXISTS (
      SELECT 1 FROM free_access_pool_assignments a
      WHERE a.user_id=users.id
    )
  `);
  d.prepare('UPDATE schema_version SET version = 17 WHERE version < 17').run();

  // v18: provider/subscription health observability (additive only).
  const subHealthCols = cols('subscriptions');
  if (!subHealthCols.includes('last_success_at')) {
    d.exec('ALTER TABLE subscriptions ADD COLUMN last_success_at INTEGER');
  }
  if (!subHealthCols.includes('consecutive_failures')) {
    d.exec('ALTER TABLE subscriptions ADD COLUMN consecutive_failures INTEGER NOT NULL DEFAULT 0');
  }
  d.exec(`CREATE TABLE IF NOT EXISTS provider_health (
    provider TEXT PRIMARY KEY,
    last_checked_at INTEGER,
    last_success_at INTEGER,
    last_error TEXT,
    last_error_kind TEXT,
    last_http_status INTEGER,
    consecutive_failures INTEGER NOT NULL DEFAULT 0,
    updated_at INTEGER NOT NULL
  )`);
  d.prepare('UPDATE schema_version SET version = 18 WHERE version < 18').run();

}

let db;
function openDb(file) {
  if (file !== ':memory:') fs.mkdirSync(path.dirname(file), { recursive: true });
  db = new DatabaseSync(file);
  db.exec('PRAGMA journal_mode = WAL;');
  db.exec('PRAGMA busy_timeout = 5000;'); // wait for a concurrent writer instead of failing
  db.exec(SCHEMA);
  const v = db.prepare('SELECT version FROM schema_version').get();
  if (!v) db.prepare('INSERT INTO schema_version(version) VALUES (1)').run();
  migrate(db);
  return db;
}
function getDb() { if (!db) throw new Error('DB not opened'); return db; }

function tx(fn) {
  const d = getDb();
  d.exec('BEGIN');
  try { const r = fn(d); d.exec('COMMIT'); return r; }
  catch (e) { d.exec('ROLLBACK'); throw e; }
}

module.exports = { openDb, getDb, tx, SCHEMA };
