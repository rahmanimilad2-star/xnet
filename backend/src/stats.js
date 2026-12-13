'use strict';

const { getDb } = require('./db');
const settings = require('./settings');
const sec = require('./security');
const guard = require('./guard');
const pasarguard = require('./pasarguard');

let running = false;

async function syncAll(log = console.log) {
  if (running) return { skipped: true, providers: {}, errors: [] };
  running = true;
  const result = {
    skipped: false,
    providers: {
      guard: { configured: false, synced: 0, missing: 0, skipped: true },
      pasarguard: { configured: false, synced: 0, missing: 0, skipped: true },
    },
    errors: [],
  };
  const db = getDb();
  try {
    const guardConfig = guard.getStoredSettings();
    const guardMappings = Number(db.prepare('SELECT COUNT(*) n FROM guard_mappings').get().n);
    if (guardConfig) {
      result.providers.guard.configured = true;
      if (guardMappings) {
        try {
          const r = await guard.syncMappedUsage(guardConfig.base_url, sec.decryptSecret(guardConfig.api_key_enc));
          result.providers.guard = { configured: true, ...r, skipped: false };
        } catch (error) {
          result.errors.push({ provider: 'guard', error: 'همگام‌سازی Guard ناموفق بود' });
          log('[stats] Guard usage sync failed');
        }
      }
    }
    const pgConfig = pasarguard.getStoredSettings();
    const pgMappings = Number(db.prepare('SELECT COUNT(*) n FROM pasarguard_mappings').get().n);
    if (pgConfig) {
      result.providers.pasarguard.configured = true;
      if (pgMappings) {
        try {
          const r = await pasarguard.syncMappedUsage();
          result.providers.pasarguard = { configured: true, ...r, skipped: false };
        } catch (error) {
          result.errors.push({ provider: 'pasarguard', error: 'همگام‌سازی PasarGuard ناموفق بود' });
          log('[stats] PasarGuard usage sync failed');
        }
      }
    }
    return result;
  } finally {
    running = false;
  }
}

function startCollector(log = console.log) {
  let stopped = false;
  let timer = null;
  const schedule = (delayMs) => {
    if (stopped) return;
    timer = setTimeout(run, delayMs);
    timer.unref();
  };
  const run = async () => {
    if (stopped) return;
    try {
      if (settings.get('sync_enabled')) await syncAll(log);
    } catch (error) {
      log('[stats] provider sync failed');
    }
    schedule(Math.max(1000, settings.get('stats_interval_seconds') * 1000));
  };
  schedule(3000);
  return { stop() { stopped = true; if (timer) clearTimeout(timer); } };
}

module.exports = { syncAll, startCollector };
