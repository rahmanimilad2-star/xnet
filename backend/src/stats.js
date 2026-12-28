'use strict';

const { getDb } = require('./db');
const settings = require('./settings');
const sec = require('./security');
const guard = require('./guard');
const pasarguard = require('./pasarguard');
const providerHealth = require('./provider-health');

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
      try {
        const apiKey = sec.decryptSecret(guardConfig.api_key_enc);
        // With no mappings there is no usage to sync, but health must still be
        // observable: a broken Guard connection should not look "never synced".
        const r = guardMappings
          ? await guard.syncMappedUsage(guardConfig.base_url, apiKey)
          : { synced: 0, missing: 0, ...(await guard.testConnection(guardConfig.base_url, apiKey)) };
        providerHealth.recordSuccess('guard');
        result.providers.guard = { configured: true, ...r, skipped: false };
      } catch (error) {
        const health = providerHealth.recordFailure('guard', error);
        result.errors.push({ provider: 'guard', error: health.last_error, kind: health.last_error_kind });
        log(`[stats] Guard sync failed (${health.last_error_kind})`);
      }
    }
    const pgConfig = pasarguard.getStoredSettings();
    const pgMappings = Number(db.prepare('SELECT COUNT(*) n FROM pasarguard_mappings').get().n);
    if (pgConfig) {
      result.providers.pasarguard.configured = true;
      try {
        const r = pgMappings
          ? await pasarguard.syncMappedUsage()
          : { synced: 0, missing: 0, ...(await pasarguard.testConnection(pgConfig.base_url, sec.decryptSecret(pgConfig.api_key_enc))) };
        providerHealth.recordSuccess('pasarguard');
        result.providers.pasarguard = { configured: true, ...r, skipped: false };
      } catch (error) {
        const health = providerHealth.recordFailure('pasarguard', error);
        result.errors.push({ provider: 'pasarguard', error: health.last_error, kind: health.last_error_kind });
        log(`[stats] PasarGuard sync failed (${health.last_error_kind})`);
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
    const intervalSeconds = Number(settings.get('stats_interval_seconds')) || 300;
    schedule(Math.max(60000, intervalSeconds * 1000));
  };
  schedule(3000);
  return { stop() { stopped = true; if (timer) clearTimeout(timer); } };
}

module.exports = { syncAll, startCollector };
