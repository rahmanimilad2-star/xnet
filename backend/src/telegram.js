'use strict';
// Telegram Bot API client. The Iran panel server cannot reach
// api.telegram.org directly, so TELEGRAM_API_BASE can point at the
// Cloudflare relay (deploy/cloudflare-telegram-relay). The bot token is
// read from env only and is never logged.
const { config } = require('./config');

function settings(overrides = {}) {
  return {
    token: overrides.token ?? config.telegramBotToken,
    apiBase: String(overrides.apiBase ?? config.telegramApiBase ?? 'https://api.telegram.org').replace(/\/+$/, ''),
    relaySecret: overrides.relaySecret ?? config.telegramRelaySecret,
    channelId: overrides.channelId ?? config.telegramChannelId ?? '@xnet3',
    adminChatId: overrides.adminChatId ?? config.telegramAdminChatId,
    timeoutMs: overrides.timeoutMs ?? 15000,
    fetchImpl: overrides.fetchImpl || globalThis.fetch,
  };
}

function isConfigured(overrides) {
  return Boolean(settings(overrides).token);
}

async function call(method, payload, overrides = {}) {
  const s = settings(overrides);
  if (!s.token) return { ok: false, skipped: true, error: 'telegram_not_configured' };
  const headers = { 'content-type': 'application/json' };
  if (s.relaySecret) headers['x-relay-secret'] = s.relaySecret;
  try {
    const response = await s.fetchImpl(`${s.apiBase}/bot${s.token}/${method}`, {
      method: 'POST',
      headers,
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(s.timeoutMs),
    });
    const body = await response.json().catch(() => null);
    if (!response.ok || !body || body.ok !== true) {
      return { ok: false, status: response.status, error: 'telegram_api_error' };
    }
    return { ok: true, result: body.result };
  } catch (error) {
    // Never include the URL (it contains the token) in errors or logs.
    return { ok: false, error: error && error.name === 'TimeoutError' ? 'telegram_timeout' : 'telegram_network_error' };
  }
}

function sendMessage(text, overrides = {}) {
  const s = settings(overrides);
  const chatId = overrides.chatId ?? s.channelId;
  return call('sendMessage', {
    chat_id: chatId,
    text,
    parse_mode: overrides.parseMode || 'HTML',
    disable_web_page_preview: overrides.disableWebPagePreview ?? false,
  }, overrides);
}

function sendPhoto(photo, caption, overrides = {}) {
  const s = settings(overrides);
  const chatId = overrides.chatId ?? s.channelId;
  return call('sendPhoto', {
    chat_id: chatId,
    photo,
    caption,
    parse_mode: overrides.parseMode || 'HTML',
  }, overrides);
}

function sendAdminAlert(text, overrides = {}) {
  const s = settings(overrides);
  if (!s.adminChatId) return Promise.resolve({ ok: false, skipped: true, error: 'telegram_admin_not_configured' });
  return sendMessage(text, { ...overrides, chatId: s.adminChatId, disableWebPagePreview: true });
}

module.exports = { call, sendMessage, sendPhoto, sendAdminAlert, isConfigured, settings };
