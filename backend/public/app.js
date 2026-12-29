'use strict';
(() => {
  const $ = (s, el = document) => el.querySelector(s);
  const $$ = (s, el = document) => [...el.querySelectorAll(s)];
  const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const GB = 1024 ** 3;
  const fa = (n) => Number(n || 0).toLocaleString('fa-IR');
  const fmtBytes = (b) => {
    if (b == null) return '—';
    const u = ['B', 'KB', 'MB', 'GB', 'TB']; let i = 0; let n = Number(b);
    while (n >= 1024 && i < u.length - 1) { n /= 1024; i++; }
    return `${n.toLocaleString('fa-IR', { maximumFractionDigits: i >= 3 ? 2 : 0 })}\u00A0${u[i]}`;
  };
  const fmtSpeed = (bps) => `${fmtBytes(bps || 0)}/s`;
  const fb = (b) => `<bdi>${fmtBytes(b)}</bdi>`; // traffic value isolated for correct RTL order
  const directMsg = (d) => {
    if (!d || (!d.configs && !d.subscriptions && (!d.errors || !d.errors.length))) return '';
    const parts = [];
    if (d.configs) parts.push(`${fa(d.configs)} کانفیگ`);
    if (d.subscriptions) parts.push(`${fa(d.subscriptions)} سابسکریپشن`);
    if (d.errors?.length) parts.push(`${fa(d.errors.length)} خطا: ${d.errors[0]}`);
    return ' · ' + parts.join(' · ');
  };
  const fmtDate = (ms) => (ms ? new Date(ms).toLocaleString('fa-IR', { dateStyle: 'medium', timeStyle: 'short' }) : '—');
  const fmtDay = (ms) => (ms ? new Date(ms).toLocaleDateString('fa-IR') : 'نامحدود');
  const toDateInput = (ms) => (ms ? new Date(ms).toISOString().slice(0, 10) : '');
  const ago = (ms) => {
    if (!ms) return 'هرگز';
    const s = Math.max(0, Math.round((Date.now() - ms) / 1000));
    if (s < 60) return 'لحظاتی پیش';
    if (s < 3600) return `${fa(Math.round(s / 60))} دقیقه پیش`;
    if (s < 86400) return `${fa(Math.round(s / 3600))} ساعت پیش`;
    return `${fa(Math.round(s / 86400))} روز پیش`;
  };
  /** Shorten long URLs/tokens in the middle so both ends stay recognisable. */
  const truncMid = (s, max = 42) => { s = String(s || ''); return s.length <= max ? s : `${s.slice(0, max - 10)}…${s.slice(-8)}`; };
  const initial = (name) => esc(String(name || '?').trim().charAt(0) || '?');
  const STATUS = { ACTIVE: ['فعال', 'ok'], BLOCKED: ['مسدود', 'bad'], EXPIRED: ['منقضی', 'warn'], QUOTA_EXCEEDED: ['اتمام حجم', 'warn'] };
  const SOURCE = { manual: 'دستی', subscription: 'Subscription', legacy: 'واردشده (قدیمی)' };
  const SCOPE = { all: 'همه کاربران', groups: 'گروه‌ها', users: 'کاربران خاص' };
  const TITLES = { dashboard: 'داشبورد', users: 'کاربران', orders: 'سفارش‌ها', 'free-access': 'دسترسی رایگان', configs: 'لینک‌ها و کانفیگ‌ها', groups: 'گروه‌ها', announcements: 'اطلاعیه‌ها', audit: 'رویدادها', settings: 'تنظیمات', pasarguard: 'PasarGuard', guard: 'Guard', monitoring: 'مانیتورینگ VPS' };

  // Small stroke icon set (inline SVG; no external assets, CSP-safe).
  const P = {
    plus: '<path d="M12 5v14M5 12h14"/>',
    refresh: '<path d="M21 12a9 9 0 0 1-15.5 6.2L3 16"/><path d="M3 12a9 9 0 0 1 15.5-6.2L21 8"/><path d="M21 3v5h-5M3 21v-5h5"/>',
    copy: '<rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1"/>',
    eye: '<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
    users: '<path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/>',
    check: '<path d="M22 11.1V12a10 10 0 1 1-5.9-9.1"/><path d="m22 4-10 10-3-3"/>',
    server: '<rect x="2" y="3" width="20" height="8" rx="2"/><rect x="2" y="13" width="20" height="8" rx="2"/><path d="M6 7h.01M6 17h.01"/>',
    link: '<path d="M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71"/><path d="M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"/>',
    search: '<circle cx="11" cy="11" r="7"/><path d="m20 20-3.5-3.5"/>',
    info: '<circle cx="12" cy="12" r="10"/><path d="M12 16v-4M12 8h.01"/>',
    activity: '<path d="M22 12h-4l-3 9L9 3l-3 9H2"/>',
    layers: '<path d="m12 2 10 5-10 5L2 7l10-5z"/><path d="m2 17 10 5 10-5"/><path d="m2 12 10 5 10-5"/>',
    plug: '<path d="M12 22v-5M9 8V2M15 8V2M18 8v5a6 6 0 0 1-12 0V8z"/>',
  };
  const ic = (n) => `<svg class="i" viewBox="0 0 24 24">${P[n] || ''}</svg>`;
  const badge = (text, cls = '') => `<span class="badge ${cls}">${esc(text)}</span>`;
  const statusBadge = (s) => { const [t, c] = STATUS[s] || [s, '']; return badge(t, c); };
  const pageHead = (title, desc, actions = '') => `<div class="page-head"><div><h1>${esc(title)}</h1>${desc ? `<p>${esc(desc)}</p>` : ''}</div>${actions ? `<div class="page-actions">${actions}</div>` : ''}</div>`;
  const copyField = (value, label = 'کپی') => `<div class="copy-field"><bdi class="mono" title="${esc(value)}">${esc(truncMid(value, 64))}</bdi><button type="button" class="btn sm" data-copy="${esc(value)}">${ic('copy')}${esc(label)}</button></div>`;
  /** Widths are applied through the CSSOM (inline style attributes are blocked by the CSP). */
  const paint = (root = document) => $$('[data-pct]', root).forEach((el) => { el.style.width = `${Math.max(0, Math.min(100, +el.dataset.pct || 0))}%`; });
  const usagePct = (u) => (u.unlimited || !u.quota_bytes ? 0 : Math.min(100, (u.used_bytes / u.quota_bytes) * 100));
  const usageBar = (u, cls = '') => {
    if (u.unlimited) return '';
    const p = usagePct(u);
    return `<div class="bar ${cls} ${p >= 100 ? 'full' : p >= 80 ? 'warn' : ''}"><i data-pct="${p}"></i></div>`;
  };

  // ---------------------------------------------------------------- API
  async function api(method, path, body) {
    const opt = { method, headers: { 'X-Requested-With': 'panel' }, credentials: 'same-origin' };
    if (body !== undefined) { opt.headers['Content-Type'] = 'application/json'; opt.body = JSON.stringify(body); }
    const r = await fetch(path, opt);
    let data = {}; try { data = await r.json(); } catch { /* empty */ }
    if (r.status === 401 && !path.endsWith('/login')) { showLogin(); throw new Error(data.error?.message || 'نشست منقضی شد'); }
    if (!r.ok) { const e = new Error(data.error?.message || `خطا (${r.status})`); e.data = data.error; throw e; }
    return data;
  }
  function toast(msg, bad) {
    const t = $('#toast'); t.textContent = msg; t.className = `toast${bad ? ' bad' : ''}`;
    clearTimeout(toast.t); toast.t = setTimeout(() => t.classList.add('hidden'), 4000);
  }
  const guard = (fn) => async (...a) => { try { await fn(...a); } catch (e) { toast(e.message, true); } };
  async function copyText(text) {
    try { await navigator.clipboard.writeText(text); } catch {
      const ta = document.createElement('textarea'); ta.value = text; ta.setAttribute('readonly', ''); ta.className = 'copy-buffer';
      document.body.appendChild(ta); ta.select(); document.execCommand('copy'); ta.remove();
    }
    toast('کپی شد');
  }
  // One delegated handler for every copy button in pages and modals.
  document.addEventListener('click', (e) => { const b = e.target.closest('[data-copy]'); if (b) { e.preventDefault(); copyText(b.dataset.copy); } });

  // -------------------------------------------------------------- modal
  // One modal system: centered overlay, fixed header, independently scrolling body,
  // sticky footer (.form-actions) with a Cancel button added automatically.
  function openModal(title, html, onSubmit, opts = {}) {
    $('#modal-title').textContent = title;
    $('#modal-body').innerHTML = html;
    $('#modal .modal-box').classList.toggle('wide', !!opts.wide);
    $('#modal').classList.remove('hidden');
    document.body.classList.add('modal-open');
    $('#modal-body').scrollTop = 0;
    const form = $('#modal-body form');
    const actions = form && form.querySelector('.form-actions');
    if (actions && !actions.querySelector('[data-cancel]')) {
      const c = document.createElement('button'); c.type = 'button'; c.className = 'btn ghost'; c.dataset.cancel = '1'; c.textContent = 'انصراف';
      c.addEventListener('click', closeModal); actions.appendChild(c);
    }
    if (form && onSubmit) {
      form.addEventListener('submit', async (ev) => {
        ev.preventDefault();
        const btn = form.querySelector('[type=submit]'); btn.disabled = true;
        const er = form.querySelector('.error'); if (er) er.textContent = '';
        try { await onSubmit(form); } catch (e) { if (er) { er.textContent = e.message; er.scrollIntoView({ block: 'nearest' }); } else toast(e.message, true); }
        finally { btn.disabled = false; }
      });
    }
    paint($('#modal-body'));
    const first = $('#modal-body input:not([type=hidden]):not([type=checkbox]), #modal-body textarea');
    if (first && !opts.noFocus) setTimeout(() => first.focus(), 30);
  }
  function closeModal() { $('#modal').classList.add('hidden'); document.body.classList.remove('modal-open'); }
  $('#modal-close').addEventListener('click', closeModal);
  $('#modal').addEventListener('click', (e) => { if (e.target.id === 'modal') closeModal(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && !$('#modal').classList.contains('hidden')) closeModal(); });
  const confirmBox = (msg) => window.confirm(msg);

  // ---------------------------------------------------------- auth/nav
  function showLogin() { closeModal(); $('#app-view').classList.add('hidden'); $('#login-view').classList.remove('hidden'); }
  async function showApp(name) {
    $('#admin-name').textContent = name;
    $('#side-admin').textContent = name;
    $('#top-avatar').textContent = String(name || 'A').charAt(0);
    $('#side-avatar').textContent = String(name || 'A').charAt(0);
    $('#login-view').classList.add('hidden'); $('#app-view').classList.remove('hidden');
    const initialPage = location.hash.slice(1) || 'dashboard';
    go(initialPage);
    refreshSysStatus();
  }
  $('#login-form').addEventListener('submit', async (e) => {
    e.preventDefault(); const f = e.target; $('#login-error').textContent = '';
    try {
      const r = await api('POST', '/api/admin/login', { username: f.username.value, password: f.password.value });
      f.password.value = ''; showApp(r.username);
    } catch (err) { $('#login-error').textContent = err.message; }
  });
  $('#logout-btn').addEventListener('click', guard(async () => { await api('POST', '/api/admin/logout'); showLogin(); }));
  const setMenu = (open) => { $('#sidebar').classList.toggle('open', open); $('#sidebar-backdrop').classList.toggle('show', open); };
  $('#menu-toggle').addEventListener('click', () => setMenu(!$('#sidebar').classList.contains('open')));
  $('#sidebar-backdrop').addEventListener('click', () => setMenu(false));
  $$('#sidebar a').forEach((a) => a.addEventListener('click', () => { go(a.dataset.page); setMenu(false); }));


  const pages = {};
  let current = 'dashboard';
  // «سرورها» menu opens the VPS monitoring page (the servers page); keep old hashes working.
  const PAGE_ALIASES = { servers: 'monitoring' };
  async function refreshSysStatus() {
    const el = $('#sys-status'); if (!el) return;
    try {
      const r = await api('GET', '/api/admin/monitoring/servers');
      const servers = r.servers || [];
      const online = servers.filter((s) => s.status === 'online').length;
      el.textContent = servers.length ? `${fa(online)} از ${fa(servers.length)} سرور آنلاین` : 'سروری ثبت نشده';
      el.className = `badge ${online ? 'ok' : 'plain'}`;
    } catch { el.textContent = 'وضعیت سرورها نامشخص'; el.className = 'badge plain'; }
  }
  function go(p) {
    p = PAGE_ALIASES[p] || p;
    if (!pages[p]) p = 'dashboard';
    current = p; location.hash = p;
    $$('#sidebar a').forEach((a) => a.classList.toggle('active', a.dataset.page === p));
    $('#top-title').textContent = TITLES[p] || '';
    $('#page').innerHTML = '<div class="loading"><span class="spinner"></span>در حال بارگذاری…</div>';
    guard(async () => { await pages[p](); paint($('#page')); })();
  }
  const reload = () => go(current);

  // ---------------------------------------------------------- dashboard
  const ACTIONS = {
    'order.approved': 'تأیید سفارش و فعال‌سازی اشتراک', 'order.rejected': 'رد سفارش', 'user.create': 'ساخت کاربر', 'user.update': 'ویرایش کاربر', 'user.delete': 'حذف کاربر', 'user.renew': 'تمدید کاربر',
    'config.create': 'افزودن کانفیگ', 'config.update': 'ویرایش کانفیگ', 'config.delete': 'حذف کانفیگ', 'config.bulk_create': 'افزودن گروهی کانفیگ', 'config.import': 'وارد کردن کانفیگ',
    'subscription.create': 'افزودن Subscription', 'subscription.update': 'ویرایش Subscription', 'subscription.delete': 'حذف Subscription', 'subscription.refresh': 'به‌روزرسانی Subscription',
'admin.login': 'ورود مدیر', 'admin.logout': 'خروج مدیر', 'user.release_device': 'آزادسازی دستگاه کاربر', 'user.zero_config_repaired': 'تعمیر کانفیگ کاربر',
'vpn.connect_failed': 'خطای اتصال کاربر',
  };

  pages.dashboard = async () => {
    const [d, ur, ar] = await Promise.all([
      api('GET', '/api/admin/dashboard'),
      api('GET', '/api/admin/users?limit=6').catch(() => ({ users: [] })),
      api('GET', '/api/admin/audit?limit=8').catch(() => ({ logs: [] })),
    ]);
    const stat = (label, value, sub, icon, cls = '') => `<div class="card stat"><div class="stat-top"><span class="l">${esc(label)}</span><span class="stat-ic ${cls}">${ic(icon)}</span></div><div><div class="n">${value}</div><div class="s">${sub}</div></div></div>`;
    const recentUsers = ur.users.slice(0, 6).map((u) => `<div class="list-row"><div class="main"><span class="avatar">${initial(u.username)}</span><div><strong>${esc(u.username)}</strong><small>${u.unlimited ? 'نامحدود' : `${fb(u.used_bytes)} از ${fb(u.quota_bytes)}`} · ${fmtDay(u.expires_at)}</small></div></div>${statusBadge(u.status)}</div>`).join('') || '<div class="list-empty">هنوز کاربری ساخته نشده</div>';
    const activity = ar.logs.map((l) => `<div class="list-row"><div class="main"><span class="act-ic">${ic('activity')}</span><div><strong>${esc(ACTIONS[l.action] || l.action)}</strong><small><bdi class="mono">${esc(l.actor)}</bdi>${l.target ? ` · <bdi class="mono">${esc(l.target)}</bdi>` : ''}</small></div></div><span class="muted">${ago(l.created_at)}</span></div>`).join('') || '<div class="list-empty">رویدادی ثبت نشده</div>';
    $('#page').innerHTML = `
      ${pageHead('داشبورد', 'نمای کلی کاربران، اشتراک‌ها و کانفیگ‌ها')}
      <div class="stats">
        ${stat('کاربران', fa(d.users.total), `${fa(d.users.online)} آنلاین · ${fa(d.users.connected_24h)} متصل در ۲۴ ساعت`, 'users')}
        ${stat('اشتراک‌های فعال', fa(d.users.ACTIVE), `${fa(d.users.EXPIRED)} منقضی · ${fa(d.users.QUOTA_EXCEEDED)} اتمام حجم`, 'check', 'ok')}
        ${stat('کانفیگ‌های سالم فعال', fa(d.configs.healthy_enabled ?? d.configs.enabled), `${fa(d.configs.enabled)} فعال از ${fa(d.configs.total)} ثبت‌شده${d.configs.errored_subscription_configs ? ` · ${fa(d.configs.errored_subscription_configs)} از اشتراک خطادار` : ''}`, 'link', 'info')}
        ${stat('مصرف ثبت‌شده', fb(d.total_traffic_bytes), 'مجموع مصرف ثبت‌شده کاربران', 'activity', 'warn')}
      </div>
      <div class="card card-pad section dashboard-note">
        <div class="section-head"><div><h3 class="m0">وضعیت سرویس</h3><div class="hint">مدیریت کاربران و کانفیگ‌ها مستقل از پنل‌های جانبی انجام می‌شود.</div></div>${badge('هسته مستقل', 'ok')}</div>
        <div class="mini-stats"><div><span>آنلاین در ۱۰ دقیقه</span><strong>${fa(d.users.online)}</strong></div><div><span>مسدود</span><strong>${fa(d.users.BLOCKED)}</strong></div><div><span>اتصال در ۲۴ ساعت</span><strong>${fa(d.users.connected_24h)}</strong></div></div>
      </div>
      ${(() => {
        const h = d.health || {};
        const zero = h.zero_config_users || [];
        const subs = h.errored_subscriptions || [];
        const free = h.errored_free_sources || [];
        const prov = h.providers || {};
        const provLine = (label, x) => {
          if (!x || !x.configured) return `<div class="list-row"><div class="main"><strong>${label}</strong><small>تنظیم نشده</small></div>${badge('غیرفعال')}</div>`;
          const err = x.health && x.health.last_error;
          return `<div class="list-row"><div class="main"><strong>${label}</strong><small>${err ? esc(err) : `آخرین بررسی ${ago(x.health && x.health.last_checked_at)}`} · ${fa(x.mapping_count)} نگاشت</small></div>${err ? badge('خطا', 'bad') : badge('سالم', 'ok')}</div>`;
        };
        const issues = zero.length + subs.length + free.length;
        return `<div class="card section">
          <div class="card-head"><h3>سلامت سرویس</h3>${issues ? badge(`${fa(issues)} مورد نیازمند توجه`, 'warn') : badge('بدون هشدار', 'ok')}</div>
          <div class="list-row"><div class="main"><strong>کاربران فعال بدون کانفیگ</strong><small>${zero.length ? `${fa(h.zero_config_paid_count || 0)} پولی · ${fa(h.zero_config_free_count || 0)} رایگان — ${zero.map((u) => `${esc(u.username)} (${u.account_type === 'free' ? 'رایگان' : 'پولی'})`).join('، ')}` : 'موردی نیست'}</small></div><span class="btn-group">${badge(fa(zero.length), zero.length ? 'bad' : 'ok')}${zero.map((u) => `<button class="btn ghost sm" data-repair-user="${u.id}">تعمیر ${esc(u.username)}</button>`).join('')}<button class="btn ghost sm" data-goto="users">کاربران</button></span></div>
          <div class="list-row"><div class="main"><strong>اشتراک‌های خطادار</strong><small>${subs.length ? subs.map((x) => `${esc(x.name)} (${fa(x.config_count)} کانفیگ حفظ‌شده)`).join('، ') : 'موردی نیست'}</small></div><span class="btn-group">${badge(fa(subs.length), subs.length ? 'warn' : 'ok')}<button class="btn ghost sm" data-goto="configs">کانفیگ‌ها</button></span></div>
          <div class="list-row"><div class="main"><strong>منابع رایگان خطادار</strong><small>${free.length ? free.map((x) => esc(x.name)).join('، ') : 'موردی نیست'}</small></div><span class="btn-group">${badge(fa(free.length), free.length ? 'warn' : 'ok')}<button class="btn ghost sm" data-goto="free-access">دسترسی رایگان</button></span></div>
          ${provLine('Guard', prov.guard)}
          ${provLine('PasarGuard', prov.pasarguard)}
        </div>`;
      })()}
      <div class="grid-2 even section">
        <div class="card"><div class="card-head"><h3>آخرین کاربران</h3><button class="btn ghost sm" data-goto="users">مشاهده همه</button></div>${recentUsers}</div>
        <div class="card"><div class="card-head"><h3>آخرین فعالیت‌ها</h3><button class="btn ghost sm" data-goto="audit">مشاهده همه</button></div>${activity}</div>
      </div>`;
    $$('#page [data-goto]').forEach((b) => b.addEventListener('click', () => go(b.dataset.goto)));
    $$('#page [data-repair-user]').forEach((b) => b.addEventListener('click', guard(async () => {
      b.disabled = true;
      try {
        const r = await api('POST', `/api/admin/users/${b.dataset.repairUser}/repair-configs`, {});
        toast(r.repaired ? `کانفیگ کاربر تعمیر شد (${fa(r.config_count)} کانفیگ)` : 'تخصیص قابل تعمیری پیدا نشد؛ از ویرایش کاربر کانفیگ یا Subscription اختصاص بده', !r.repaired);
        reload();
      } finally { b.disabled = false; }
    })));
  };

  // -------------------------------------------------------------- users
  let cache = { groups: [], configs: [], users: [], subs: [] };
  async function loadRefs() {
    const [g, c, sub] = await Promise.all([api('GET', '/api/admin/groups'), api('GET', '/api/admin/configs'), api('GET', '/api/admin/subscriptions')]);
    cache.groups = g.groups; cache.configs = c.configs; cache.subs = sub.subscriptions;
  }
  const groupOptions = (sel) => `<option value="">— بدون گروه —</option>${(Array.isArray(cache.groups) ? cache.groups : []).map((g) => `<option value="${g.id}" ${g.id === sel ? 'selected' : ''}>${esc(g.name)}</option>`).join('')}`;
  const configChecklist = (selected = []) => `<div class="checklist">${(Array.isArray(cache.configs) ? cache.configs : []).filter((c) => c.scope === 'users').map((c) => `
      <label><input type="checkbox" name="config_ids" value="${c.id}" ${selected.includes(c.id) ? 'checked' : ''}> ${esc(c.name)} <span class="muted">${esc(c.country)} · ${esc(c.protocol)}${c.enabled ? '' : ' · غیرفعال'}</span></label>`).join('') || '<span class="muted">کانفیگی با دامنه «کاربران خاص» وجود ندارد</span>'}</div>`;
  const groupName = (id) => cache.groups.find((g) => g.id === id)?.name;

  pages.users = async () => {
    await loadRefs();
    const { users } = await api('GET', '/api/admin/users');
    cache.users = users;
    $('#page').innerHTML = `
      ${pageHead('کاربران', 'مدیریت حساب‌ها، اشتراک‌ها و دسترسی به کانفیگ‌ها', `<button class="btn primary" id="add-user">${ic('plus')}افزودن کاربر</button>`)}
      <div class="toolbar">
        <div class="search">${ic('search')}<input id="user-q" placeholder="جستجوی نام کاربری یا یادداشت…"></div>
        <span class="spacer"></span><span class="muted" id="user-count"></span>
      </div>
      <div class="table-wrap"><table><thead><tr><th>کاربر</th><th>اشتراک</th><th>مصرف</th><th>انقضا</th><th>وضعیت</th><th class="actions">عملیات</th></tr></thead>
      <tbody id="users-body"></tbody></table></div>`;
    const render = (q) => {
      const list = users.filter((u) => !q || u.username.toLowerCase().includes(q) || (u.note || '').toLowerCase().includes(q));
      $('#user-count').textContent = `${fa(list.length)} کاربر`;
      $('#users-body').innerHTML = list.map((u) => `<tr>
          <td><div class="user-cell"><span class="avatar">${initial(u.username)}</span><div class="meta"><strong>${esc(u.username)}</strong>${u.note ? `<span class="sub-line trunc">${esc(u.note)}</span>` : `<span class="sub-line">آخرین اتصال: ${ago(u.last_connect_at)}</span>`}</div></div></td>
          <td class="num"><bdi>${u.unlimited ? 'نامحدود' : fmtBytes(u.quota_bytes)}</bdi><span class="sub-line">${esc(groupName(u.group_id) || 'بدون گروه')} · ${fa(u.allowed_config_count)} کانفیگ</span></td>
          <td class="num"><bdi>${fmtBytes(u.used_bytes)}</bdi> <span class="muted">از</span> <bdi>${u.unlimited ? 'نامحدود' : fmtBytes(u.quota_bytes)}</bdi>${usageBar(u)}</td>
          <td class="num">${fmtDay(u.expires_at)}${u.days_left != null ? `<span class="sub-line">${fa(u.days_left)} روز مانده</span>` : ''}</td>
          <td><div class="badges">${statusBadge(u.status)}${u.online ? badge('آنلاین', 'info') : ''}</div></td>
          <td class="actions"><div class="btn-group">
            <button class="btn sm primary-soft" data-act="detail" data-id="${u.id}">${ic('eye')}مشاهده</button>
            <button class="btn sm ghost" data-act="edit" data-id="${u.id}">ویرایش</button>
            ${u.status === 'ACTIVE' && !u.allowed_config_count ? `<button class="btn sm primary-soft" data-act="repair" data-id="${u.id}">تعمیر کانفیگ</button>` : ''}
            <button class="btn sm ghost" data-act="renew" data-id="${u.id}">تمدید</button>
            <button class="btn sm ghost" data-act="toggle" data-id="${u.id}">${u.user_status === 'blocked' ? 'رفع مسدودی' : 'مسدود'}</button>
            <button class="btn sm ${u.device_session_active ? 'primary-soft' : 'ghost'}" data-act="release" data-id="${u.id}" ${u.device_session_active ? '' : 'disabled title="این کاربر Session فعالی ندارد"'}>${u.device_session_active ? 'Reset Session' : 'بدون Session فعال'}</button>
            <button class="btn sm ghost" data-act="del" data-id="${u.id}">حذف</button>
          </div></td></tr>`).join('') || `<tr><td colspan="6" class="empty">${q ? 'کاربری با این جستجو پیدا نشد' : 'هنوز کاربری ساخته نشده است'}</td></tr>`;
      paint($('#users-body'));
    };
    render('');
    $('#user-q').addEventListener('input', (e) => render(e.target.value.trim().toLowerCase()));
    $('#add-user').addEventListener('click', () => userForm());
    $('#users-body').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('button[data-act]'); if (!b) return;
      const u = users.find((x) => x.id === +b.dataset.id);
      await userAction(b.dataset.act, u);
    }));
  };

  async function userAction(act, u) {
    if (act === 'detail') userDetail(u);
    if (act === 'edit') userForm(u);
    if (act === 'renew') renewForm(u);
    if (act === 'repair') {
      const r = await api('POST', `/api/admin/users/${u.id}/repair-configs`, {});
      toast(r.repaired ? `کانفیگ کاربر تعمیر شد (${fa(r.config_count)} کانفیگ)` : 'تخصیص قابل تعمیری پیدا نشد؛ از ویرایش کاربر کانفیگ یا Subscription اختصاص بده', !r.repaired);
      reload();
    }
    if (act === 'toggle') { await api('PUT', `/api/admin/users/${u.id}`, { status: u.user_status === 'blocked' ? 'active' : 'blocked' }); closeModal(); toast('وضعیت تغییر کرد'); reload(); }
    if (act === 'release' && confirmBox(`Session کاربر «${u.username}» ریست شود؟ ورود فعلی او باطل می‌شود و می‌تواند دوباره با نام کاربری و رمز خودش وارد شود. حساب، اشتراک و حجم تغییری نمی‌کند.`)) {
      const r = await api('POST', `/api/admin/users/${u.id}/release-device`);
      const released = !!r.released;
      closeModal();
      toast(released ? 'Session ریست شد؛ کاربر می‌تواند دوباره وارد شود' : 'این کاربر Session فعالی نداشت', false);
      reload();
    }
    if (act === 'del' && confirmBox(`کاربر «${u.username}» حذف شود؟ این عملیات قابل بازگشت نیست.`)) { await api('DELETE', `/api/admin/users/${u.id}`); closeModal(); toast('کاربر حذف شد'); reload(); }
  }

  function userDetail(u) {
    const remaining = u.unlimited ? 'نامحدود' : fmtBytes(Math.max(0, u.quota_bytes - u.used_bytes));
    const configs = (u.config_ids || []).map((id) => cache.configs.find((c) => c.id === id)).filter(Boolean);
    const subs = u.subscriptions || [];
    const section = (title, meta, body) => `<section class="ud-section"><header><h3>${esc(title)}</h3><span class="muted">${meta}</span></header>${body}</section>`;
    openModal(`کاربر ${u.username}`, `
      <div class="ud-head">
        <div class="ud-id"><span class="avatar lg">${initial(u.username)}</span><div><h2>${esc(u.username)}</h2>
          <div class="badges">${statusBadge(u.status)}${u.online ? badge('آنلاین', 'info') : badge('آفلاین')}</div></div></div>
        <div class="btn-group">
          <button class="btn sm" data-uact="edit">ویرایش</button>
          <button class="btn sm" data-uact="renew">تمدید / حجم</button>
          <button class="btn sm" data-uact="toggle">${u.user_status === 'blocked' ? 'رفع مسدودی' : 'مسدود'}</button>
          <button class="btn sm ${u.device_session_active ? 'primary-soft' : 'ghost'}" data-uact="release" ${u.device_session_active ? '' : 'disabled title="این کاربر Session فعالی ندارد"'}>${u.device_session_active ? 'Reset Session' : 'بدون Session فعال'}</button>
          <button class="btn sm danger" data-uact="del">حذف</button>
        </div>
      </div>
      <div class="ud-stats">
        <div class="ud-stat"><span>مصرف‌شده</span><strong><bdi>${fmtBytes(u.used_bytes)}</bdi></strong><small>از ${u.unlimited ? 'نامحدود' : fb(u.quota_bytes)}</small></div>
        <div class="ud-stat"><span>باقی‌مانده</span><strong><bdi>${remaining}</bdi></strong><small>${u.unlimited ? 'بدون سقف حجم' : `${fa(Math.round(100 - usagePct(u)))}٪ از سهمیه`}</small></div>
        <div class="ud-stat"><span>انقضا</span><strong>${fmtDay(u.expires_at)}</strong><small>${u.days_left != null ? `${fa(u.days_left)} روز مانده` : 'بدون تاریخ انقضا'}</small></div>
        <div class="ud-stat"><span>اتصال</span><strong>${u.online ? 'آنلاین' : 'آفلاین'}</strong><small>آخرین اتصال: ${ago(u.last_connect_at)}</small></div>
      </div>
      ${usageBar(u, 'lg')}
      ${section('Subscription', `${fa(subs.length)} مورد`, subs.length ? subs.map((s) => `<div class="list-row"><div class="main"><div><strong>${esc(s.name)}</strong><small>${fa(s.last_count)} کانفیگ · ${!s.enabled ? 'غیرفعال' : s.last_error ? 'خطا در آخرین دریافت' : s.last_invalid_count ? `فعال · ${fa(s.last_invalid_count)} لینک نامعتبر` : 'فعال'}</small></div></div></div><div class="list-row">${copyField(s.url, 'کپی Subscription')}</div>`).join('') : '<div class="list-empty">Subscription اختصاصی برای این کاربر ثبت نشده است</div>')}
      ${section('کانفیگ‌ها', `${fa(configs.length)} کانفیگ اختصاصی · ${fa(u.allowed_config_count)} در دسترس`, configs.length ? configs.map((c) => `<div class="list-row"><div class="main"><span class="act-ic">${ic('link')}</span><div><strong>${esc(c.name)}</strong><small><bdi class="mono">${esc(c.protocol)}</bdi> · <bdi class="mono">${esc(c.endpoint)}</bdi>${c.country ? ` · ${esc(c.country)}` : ''}</small></div></div><div class="btn-group">${c.enabled ? '' : badge('غیرفعال')}<button class="btn sm" data-copy="${esc(c.link || '')}">${ic('copy')}کپی کانفیگ</button></div></div>`).join('') : '<div class="list-empty">کانفیگ اختصاصی ندارد؛ کانفیگ‌های عمومی/گروهی همچنان در دسترس‌اند</div>')}
      <div class="ud-meta"><span>ساخته‌شده: ${fmtDate(u.created_at)}</span><span>آخرین ورود به اپ: ${fmtDate(u.last_login_at)}</span>${u.note ? `<span>یادداشت: ${esc(u.note)}</span>` : ''}</div>
    `, null, { wide: true, noFocus: true });
    $$('#modal-body [data-uact]').forEach((b) => b.addEventListener('click', guard(async () => {
      const act = b.dataset.uact;
      if (act === 'edit' || act === 'renew') { closeModal(); return userAction(act, u); }
      b.disabled = true;
      try { await userAction(act, u); } finally { b.disabled = false; }
    })));
  }

  function userForm(u) {
    const edit = !!u;
    openModal(edit ? `ویرایش ${u.username}` : 'افزودن کاربر', `
      <form class="grid2" novalidate>
        <div class="form-section">حساب کاربری</div>
        <label>نام کاربری<input name="username" class="ltr" value="${esc(u?.username)}" required pattern="[a-zA-Z0-9._\\-]{3,32}" title="۳ تا ۳۲ کاراکتر انگلیسی، عدد، . _ -"><span class="hint">۳ تا ۳۲ کاراکتر انگلیسی، عدد، . _ -</span></label>
        <label>رمز عبور ${edit ? '<span class="muted">(خالی = بدون تغییر)</span>' : ''}<input name="password" class="ltr" type="password" minlength="6" ${edit ? '' : 'required'} autocomplete="new-password"><span class="hint">حداقل ۶ کاراکتر؛ برای ورود به اپ</span></label>
        <div class="form-section">اشتراک</div>
        <label>حجم کل (GB) <input name="quota_gb" type="number" step="0.01" min="0" value="${u ? +(u.quota_bytes / GB).toFixed(2) : 50}"><span class="hint">۰ = نامحدود</span></label>
        ${edit ? `<label>تاریخ انقضا (میلادی)<input name="expires" type="date" class="ltr" value="${toDateInput(u.expires_at)}"><span class="hint">خالی = بدون انقضا</span></label>`
              : '<label>مدت اعتبار (روز)<input name="days" type="number" min="0" value="30"><span class="hint">۰ = بدون انقضا</span></label>'}
        <label>گروه<select name="group_id">${groupOptions(u?.group_id)}</select></label>
        <label>یادداشت<input name="note" value="${esc(u?.note)}" placeholder="اختیاری"></label>

        <label class="full">لینک کانفیگ یا آدرس Subscription <span class="muted">(اختیاری — هر مورد در یک خط)</span>
          <textarea name="direct_links" class="ltr" placeholder="https://...&#10;vless://..."></textarea>
          <span class="hint">می‌توانید مستقیم لینک Subscription یا کانفیگ را اینجا وارد کنید تا همزمان به همین کاربر اختصاص داده شود.</span>
        </label>
        <div class="form-section">پیشرفته</div>
        <div class="full"><div class="sub">کانفیگ‌های اختصاصی</div>${configChecklist(u?.config_ids)}</div>
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">${edit ? 'ذخیره تغییرات' : 'ایجاد کاربر'}</button></div>
      </form>`, async (f) => {
      const username = f.username.value.trim();
      if (!/^[a-zA-Z0-9._-]{3,32}$/.test(username)) throw new Error('نام کاربری باید ۳ تا ۳۲ کاراکتر انگلیسی، عدد یا . _ - باشد');
      if (!edit && f.password.value.length < 6) throw new Error('رمز عبور باید حداقل ۶ کاراکتر باشد');
      if (edit && f.password.value && f.password.value.length < 6) throw new Error('رمز عبور باید حداقل ۶ کاراکتر باشد');
      const quota = Number(f.quota_gb.value || 0);
      if (!Number.isFinite(quota) || quota < 0) throw new Error('حجم باید عدد صفر یا بیشتر باشد');
      const body = {
        username, quota_gb: quota,
        group_id: f.group_id.value ? +f.group_id.value : null, note: f.note.value,
        config_ids: $$('input[name=config_ids]:checked', f).map((x) => +x.value),
        direct_links: f.direct_links ? f.direct_links.value.trim() : '',
      };
      if (f.password.value) body.password = f.password.value;
      if (edit) body.expires_at = f.expires.value ? new Date(`${f.expires.value}T23:59:59`).getTime() : null;
      else {
        const days = Number(f.days.value || 0);
        if (!Number.isInteger(days) || days < 0) throw new Error('مدت اعتبار باید عدد صحیح صفر یا بیشتر باشد');
        body.days = days;
      }
      const r = await api(edit ? 'PUT' : 'POST', edit ? `/api/admin/users/${u.id}` : '/api/admin/users', body);
      const bad = !!r.direct_links?.errors?.length;
      closeModal(); toast(`${edit ? 'تغییرات ذخیره شد' : 'کاربر ایجاد شد'}${directMsg(r.direct_links)}`, bad); reload();
    });

  }
  function renewForm(u) {
    openModal(`تمدید / تغییر حجم: ${u.username}`, `
      <form class="grid2">
        <div class="callout full">${ic('info')}<span>انقضای فعلی: <strong>${fmtDay(u.expires_at)}</strong> · حجم فعلی: <strong><bdi>${u.unlimited ? 'نامحدود' : fmtBytes(u.quota_bytes)}</bdi></strong> · مصرف: <strong><bdi>${fmtBytes(u.used_bytes)}</bdi></strong></span></div>
        <label>افزودن روز<input name="add_days" type="number" min="0" value="30"></label>
        <label>افزودن حجم (GB)<input name="add_gb" type="number" min="0" step="0.01" value="0"></label>
        <label class="switch full"><input type="checkbox" name="reset_usage"> صفر کردن مصرف (شروع دوره جدید)</label>
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">اعمال</button></div>
      </form>`, async (f) => {
      const r = await api('POST', `/api/admin/users/${u.id}/renew`, { add_days: +f.add_days.value || 0, add_gb: +f.add_gb.value || 0, reset_usage: f.reset_usage.checked });
      closeModal(); toast('اشتراک به‌روز شد'); reload();
    });
  }

  // ------------------------------------------------------------- orders
  const ORDER_STATUS = {
    pending_receipt: ['در انتظار رسید', 'warn'],
    approved: ['تأیید و فعال شد', 'ok'],
    rejected: ['رد شد', 'bad'],
  };
  pages.orders = async () => {
    $('#page').innerHTML = `
      ${pageHead('سفارش‌ها', 'کد سفارش رسید را جست‌وجو کن؛ بعد از بررسی پرداخت، اشتراک را تأیید و فعال کن')}
      <div class="toolbar">
        <div class="search">${ic('search')}<input id="order-q" type="search" placeholder="کد سفارش، نام کاربری یا پلن…" aria-label="جست‌وجوی سفارش"></div>
        <select id="order-status" class="order-filter" aria-label="وضعیت سفارش">
          <option value="">همه وضعیت‌ها</option>
          <option value="pending_receipt" selected>در انتظار رسید</option>
          <option value="approved">تأییدشده</option>
          <option value="rejected">ردشده</option>
        </select>
        <span class="spacer"></span><span class="muted" id="order-count"></span>
      </div>
      <div class="table-wrap"><table><thead><tr>
        <th>کد سفارش</th><th>کاربر</th><th>پلن</th><th>مبلغ</th><th>ثبت</th><th>وضعیت</th><th class="actions">عملیات</th>
      </tr></thead><tbody id="orders-body"><tr><td colspan="7" class="empty">در حال بارگذاری…</td></tr></tbody></table></div>
      <p class="hint section">تأیید سفارش، حساب رایگان را پولی می‌کند؛ برای اشتراک فعال حجم و مدت را اضافه می‌کند و برای اشتراک منقضی یا تمام‌شده دوره تازه می‌سازد. تأیید دوباره همان سفارش، حجم یا مدت را دوباره اضافه نمی‌کند.</p>`;
    let orders = [];
    let requestNo = 0;
    const render = () => {
      $('#order-count').textContent = `${fa(orders.length)} سفارش`;
      $('#orders-body').innerHTML = orders.map((o) => {
        const [label, cls] = ORDER_STATUS[o.status] || [o.status, ''];
        const plan = o.plan_snapshot || {};
        const quota = plan.unlimited || o.quota_gb == null ? 'نامحدود' : `${fa(o.quota_gb)} گیگ`;
        return `<tr>
          <td><div class="btn-group"><bdi class="mono"><strong>${esc(o.code || '—')}</strong></bdi>
            ${o.code ? `<button class="btn sm ghost" data-copy="${esc(o.code)}" aria-label="کپی کد سفارش">${ic('copy')}کپی</button>` : ''}</div></td>
          <td><strong>${esc(o.username || '—')}</strong><span class="sub-line">${o.account_type === 'free' ? 'حساب رایگان' : 'حساب پولی'}${o.pasarguard_mapped ? ' · PasarGuard' : ''}</span></td>
          <td>${esc(o.plan_name || plan.name || '—')}<span class="sub-line">${quota} · ${fa(o.duration_days || plan.duration_days || 0)} روز</span></td>
          <td class="num"><strong>${fa(o.amount_toman)} تومان</strong></td>
          <td class="num">${fmtDate(o.created_at)}<span class="sub-line">${ago(o.created_at)}</span></td>
          <td>${badge(label, cls)}${o.reviewed_at ? `<span class="sub-line">${fmtDate(o.reviewed_at)}${o.reviewed_by ? ` · ${esc(o.reviewed_by)}` : ''}</span>` : ''}</td>
          <td class="actions"><div class="btn-group">
            ${o.status === 'pending_receipt' ? `
              <button class="btn sm primary" data-order-act="approve" data-id="${o.id}">تأیید و فعال‌سازی</button>
              <button class="btn sm danger" data-order-act="reject" data-id="${o.id}">رد</button>`
              : `<span class="muted">${o.status === 'approved' ? 'فعال‌سازی انجام شده' : 'بررسی تمام شده'}</span>`}
          </div></td></tr>`;
      }).join('') || '<tr><td colspan="7" class="empty">سفارشی با این جست‌وجو و وضعیت پیدا نشد</td></tr>';
    };
    const load = guard(async () => {
      const mine = ++requestNo;
      const q = $('#order-q').value.trim();
      const status = $('#order-status').value;
      const params = new URLSearchParams({ limit: '100' });
      if (q) params.set('q', q);
      if (status) params.set('status', status);
      const r = await api('GET', `/api/admin/orders?${params}`);
      if (mine !== requestNo || current !== 'orders') return;
      orders = r.orders || [];
      render();
    });
    let timer;
    $('#order-q').addEventListener('input', () => { clearTimeout(timer); timer = setTimeout(load, 250); });
    $('#order-status').addEventListener('change', load);
    $('#orders-body').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('button[data-order-act]'); if (!b) return;
      const order = orders.find((x) => x.id === +b.dataset.id); if (!order) return;
      const approve = b.dataset.orderAct === 'approve';
      const message = approve
        ? `پرداخت سفارش ${order.code} برای «${order.username}» بررسی شد؟\nپلن: ${order.plan_name || ''}\nمبلغ: ${fa(order.amount_toman)} تومان\nبا تأیید، اشتراک فعال/تمدید می‌شود.`
        : `سفارش ${order.code} برای «${order.username}» رد شود؟ اشتراکی فعال نمی‌شود.`;
      if (!confirmBox(message)) return;
      b.disabled = true;
      try {
        const r = await api('POST', `/api/admin/orders/${order.id}/${approve ? 'approve' : 'reject'}`, {});
        if (approve) {
          const configs = r.user?.allowed_config_count;
          toast(r.already
            ? 'این سفارش قبلاً تأیید شده بود؛ دوباره فعال‌سازی انجام نشد'
            : `سفارش تأیید و اشتراک فعال شد${configs == null ? '' : ` · ${fa(configs)} کانفیگ در دسترس`}`,
            configs === 0);
          if (configs === 0) toast('اشتراک فعال شد، اما هنوز کانفیگی برای کاربر در دسترس نیست؛ از بخش کاربران کانفیگ یا Subscription اختصاص بده', true);
        } else {
          toast(r.already ? 'این سفارش قبلاً رد شده بود' : 'سفارش رد شد');
        }
        await load();
      } finally { b.disabled = false; }
    }));
    await load();
  };

  // ------------------------------------------------------------ configs
  // Presentation-only grouping. Every config stays an independent record in the backend;
  // the page just shows them under the thing that really owns them:
  //   1. configs with subscription_id        -> grouped under that Subscription
  //   2. Legacy imported configs assigned to exactly one user -> grouped under that user
  //   3. everything else (manual, shared)    -> listed individually
  const subHealth = (x) => (!x.enabled ? badge('غیرفعال') : x.last_error ? `<span class="badge warn" title="${esc(x.last_error)}">خطا</span>` : x.last_fetch_at ? `${badge('فعال', 'ok')}${x.last_invalid_count ? `<span class="badge warn" title="${fa(x.last_invalid_count)} لینک نامعتبر رد شد">${fa(x.last_invalid_count)} نامعتبر</span>` : ''}` : badge('دریافت نشده', 'warn'));
  const regionName = (() => { try { const d = new Intl.DisplayNames(['fa'], { type: 'region' }); return (cc) => { try { return d.of(cc); } catch { return cc; } }; } catch { return (cc) => cc; } })();
  /** Location label of one config, read from its own data: flag emoji in the name, then its country field, then its name. */
  function locationOf(c) {
    const flag = String(c.name || '').match(/([\u{1F1E6}-\u{1F1FF}]{2})/u);
    if (flag) {
      const cc = [...flag[1]].map((ch) => String.fromCharCode(ch.codePointAt(0) - 0x1F1E6 + 65)).join('');
      return { flag: flag[1], label: regionName(cc) };
    }
    if (c.country) return { flag: '', label: c.country };
    return { flag: '', label: c.name || c.endpoint || `#${c.id}` };
  }
  const locationsLine = (configs, max = 4) => {
    const seen = new Map();
    configs.forEach((c) => { const l = locationOf(c); if (!seen.has(l.label)) seen.set(l.label, l); });
    const all = [...seen.values()];
    if (!all.length) return '<span class="muted">بدون کانفیگ</span>';
    const shown = all.slice(0, max).map((l) => `<span>${l.flag ? `${l.flag} ` : ''}${esc(l.label)}</span>`).join('<i>·</i>');
    return `${shown}${all.length > max ? `<i>·</i><span class="muted">+${fa(all.length - max)} مورد دیگر</span>` : ''}`;
  };
  const usernames = (ids) => (ids || []).map((id) => cache.users.find((u) => u.id === id)?.username).filter(Boolean);
  const scopeLine = (scope, userIds, groupIds) => {
    if (scope === 'all') return 'همه کاربران';
    if (scope === 'groups') { const g = (groupIds || []).map(groupName).filter(Boolean); return `گروه‌ها · ${g.length ? g.join('، ') : '—'}`; }
    return `کاربر خاص · ${fa((userIds || []).length)} کاربر`;
  };

  function buildGroups() {
    const groups = [];
    const used = new Set();
    for (const s of cache.subs) {
      const configs = (Array.isArray(cache.configs) ? cache.configs : []).filter((c) => c.subscription_id === s.id);
      configs.forEach((c) => used.add(c.id));
      const owners = s.scope === 'users' ? usernames(s.user_ids) : [];
      groups.push({ key: `s${s.id}`, kind: 'sub', sub: s, configs,
        title: owners.length === 1 ? owners[0] : s.name,
        subtitle: owners.length === 1 && s.name !== owners[0] ? s.name : '',
        scope: scopeLine(s.scope, s.user_ids, s.group_ids), url: s.url });
    }
    const byUser = new Map();
    for (const c of cache.configs) {
      if (used.has(c.id) || c.source !== 'legacy' || c.scope !== 'users' || c.user_ids.length !== 1) continue;
      const uid = c.user_ids[0];
      if (!byUser.has(uid)) byUser.set(uid, []);
      byUser.get(uid).push(c); used.add(c.id);
    }
    for (const [uid, configs] of byUser) {
      const user = cache.users.find((u) => u.id === uid);
      groups.push({ key: `u${uid}`, kind: 'user', user, configs, title: user?.username || `کاربر #${uid}`, subtitle: '', scope: 'کاربر خاص · ۱ کاربر', url: '' });
    }
    const standalone = (Array.isArray(cache.configs) ? cache.configs : []).filter((c) => !used.has(c.id));
    return { groups, standalone };
  }
  const groupStatus = (g) => {
    const off = g.configs.filter((c) => !c.enabled).length;
    const main = g.kind === 'sub' ? subHealth(g.sub) : (off === g.configs.length ? badge('غیرفعال') : badge('فعال', 'ok'));
    return `${main}${off && off < g.configs.length ? badge(`${fa(off)} غیرفعال`, 'warn') : ''}`;
  };
  const moreMenu = (items) => `<details class="more"><summary class="btn sm ghost" aria-label="بیشتر">⋯</summary><div class="menu">${items}</div></details>`;
  function groupRow(g) {
    const kindLabel = g.kind === 'sub' ? 'Subscription' : 'کانفیگ‌های اختصاصی کاربر';
    return `<div class="group-row" data-key="${g.key}">
      <div class="g-main">
        <span class="act-ic">${ic(g.kind === 'sub' ? 'link' : 'users')}</span>
        <div class="g-text">
          <div class="g-title"><strong>${esc(g.title)}</strong>${g.subtitle ? `<span class="muted trunc">${esc(g.subtitle)}</span>` : ''}</div>
          <div class="g-meta"><span>${kindLabel}</span><i>·</i><span>${fa(g.configs.length)} کانفیگ</span><i>·</i><span>${esc(g.scope)}</span>${g.kind === 'sub' ? `<i>·</i><span>به‌روزرسانی ${ago(g.sub.last_fetch_at)}</span>` : ''}</div>
          <div class="loc-line">${locationsLine(g.configs)}</div>
        </div>
      </div>
      <div class="g-side">
        <div class="badges">${groupStatus(g)}</div>
        ${g.url ? `<bdi class="mono trunc g-url" title="${esc(g.url)}">${esc(truncMid(g.url, 34))}</bdi>` : ''}
        <div class="btn-group">
          <button class="btn sm primary-soft" data-act="view">${ic('eye')}مشاهده</button>
          ${g.url ? `<button class="btn sm ghost" data-copy="${esc(g.url)}">${ic('copy')}کپی لینک</button>` : `<button class="btn sm ghost" data-copy="${esc(g.configs.map((c) => c.link).join('\n'))}">${ic('copy')}کپی کانفیگ‌ها</button>`}
          <button class="btn sm ghost" data-act="edit">ویرایش</button>
          ${g.kind === 'sub' ? moreMenu(`<button type="button" data-act="refresh">${ic('refresh')}به‌روزرسانی Subscription</button><button type="button" class="danger" data-act="del">حذف Subscription و کانفیگ‌هایش</button>`) : ''}
        </div>
      </div>
    </div>`;
  }
  /** One config inside a group's detail view, with its own actions. */
  const configRow = (c) => { const l = locationOf(c); return `<div class="list-row cfg-row" data-cid="${c.id}">
      <div class="main"><span class="loc-flag">${l.flag || ic('link')}</span><div><strong>${esc(l.label)}</strong><small><bdi class="mono">${esc(c.protocol)}</bdi> · <bdi class="mono">${esc(c.endpoint)}</bdi> · اولویت ${fa(c.priority)}${l.label !== c.name ? ` · ${esc(c.name)}` : ''}</small></div></div>
      <div class="btn-group">${c.enabled ? badge('فعال', 'ok') : badge('غیرفعال')}
        <button class="btn sm ghost" data-copy="${esc(c.link || '')}">کپی</button>
        <button class="btn sm ghost" data-cact="edit">ویرایش</button>
        <button class="btn sm ghost" data-cact="toggle">${c.enabled ? 'غیرفعال' : 'فعال'}</button>
        <button class="btn sm ghost" data-cact="del">حذف</button></div></div>`; };

  async function configAction(act, c) {
    if (act === 'edit') { closeModal(); configForm(c); return false; }
    if (act === 'toggle') { await api('PUT', `/api/admin/configs/${c.id}`, { enabled: !c.enabled }); toast('وضعیت تغییر کرد'); return true; }
    if (act === 'del' && confirmBox(`کانفیگ «${c.name}» حذف شود؟`)) { await api('DELETE', `/api/admin/configs/${c.id}`); toast('حذف شد'); return true; }
    return false;
  }
  async function subAction(act, x) {
    if (act === 'refresh') { const r = await api('POST', `/api/admin/subscriptions/${x.id}/refresh`); toast(subMsg(r.refresh), !r.refresh.ok); return true; }
    if (act === 'edit') { closeModal(); subForm(x); return false; }
    if (act === 'del' && confirmBox(`Subscription «${x.name}» و همه کانفیگ‌هایش حذف شوند؟`)) { await api('DELETE', `/api/admin/subscriptions/${x.id}`); closeModal(); toast('حذف شد'); return true; }
    return false;
  }

  pages.configs = async () => {
    await loadRefs();
    const { users } = await api('GET', '/api/admin/users');
    cache.users = users;
    const target = (c) => c.scope === 'all' ? 'همه کاربران' : c.scope === 'groups'
      ? c.group_ids.map((id) => groupName(id)).filter(Boolean).join('، ') || '—'
      : `${fa(c.user_ids.length)} کاربر`;
    const { groups, standalone } = buildGroups();
    $('#page').innerHTML = `
      ${pageHead('لینک‌ها و کانفیگ‌ها', 'هر Subscription یا کاربر یک ردیف است؛ کانفیگ‌های هر کدام در «مشاهده»', `
        <button class="btn ghost" id="bulk-cfg">افزودن گروهی</button>
        <button class="btn ghost" id="add-cfg">کانفیگ تکی</button>
        <button class="btn" id="add-sub">${ic('link')}افزودن Subscription</button>
        <button class="btn primary" id="import-cfg">${ic('plus')}افزودن لینک</button>`)}
      <div class="section-head"><div><h2>Subscriptionها و کانفیگ‌های کاربران</h2><p>${fa(groups.length)} مورد · ${fa(groups.reduce((n, g) => n + g.configs.length, 0))} کانفیگ</p></div></div>
      <div class="card group-list" id="sub-body">${groups.map(groupRow).join('') || '<div class="list-empty">Subscription یا کانفیگ کاربری ثبت نشده است</div>'}</div>

      <div class="section">
        <div class="section-head"><div><h2>کانفیگ‌های مستقل</h2><p>کانفیگ‌های دستی یا اشتراکی که به Subscription یا کاربر مشخصی تعلق ندارند</p></div><span class="badge plain">${fa(standalone.length)} کانفیگ</span></div>
        <div class="table-wrap"><table class="compact"><thead><tr><th>نام</th><th>منبع</th><th>پروتکل</th><th>سرور</th><th>تخصیص</th><th>اولویت</th><th>وضعیت</th><th class="actions">عملیات</th></tr></thead><tbody id="cfg-body">
        ${standalone.map((c) => `<tr><td><strong>${esc(c.name)}</strong>${c.country ? `<span class="sub-line">${esc(c.country)}</span>` : ''}</td>
          <td><span class="badge plain ${c.source === 'legacy' ? 'brand' : c.source === 'subscription' ? 'info' : ''}">${SOURCE[c.source] || 'دستی'}</span></td>
          <td><bdi class="mono">${esc(c.protocol)}</bdi></td><td class="cell-trunc"><bdi class="mono trunc" title="${esc(c.endpoint)}">${esc(c.endpoint)}</bdi></td>
          <td>${SCOPE[c.scope]}<span class="sub-line">${esc(target(c))}</span></td>
          <td class="num">${fa(c.priority)}</td>
          <td>${c.enabled ? badge('فعال', 'ok') : badge('غیرفعال')}</td>
          <td class="actions"><div class="btn-group"><button class="btn sm ghost" data-copy="${esc(c.link || '')}">کپی</button><button class="btn sm ghost" data-act="edit" data-id="${c.id}">ویرایش</button>
            <button class="btn sm ghost" data-act="toggle" data-id="${c.id}">${c.enabled ? 'غیرفعال' : 'فعال'}</button>
            <button class="btn sm ghost" data-act="del" data-id="${c.id}">حذف</button></div></td></tr>`).join('') || '<tr><td colspan="8" class="empty">کانفیگ مستقلی وجود ندارد</td></tr>'}
        </tbody></table></div>
      </div>`;
    $('#add-cfg').addEventListener('click', () => configForm());
    $('#bulk-cfg').addEventListener('click', () => bulkForm());
    $('#add-sub').addEventListener('click', () => subForm());
    $('#import-cfg').addEventListener('click', () => importForm());
    $('#sub-body').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('[data-act]'); if (!b) return;
      const g = groups.find((x) => x.key === b.closest('.group-row').dataset.key);
      b.closest('details')?.removeAttribute('open');
      if (b.dataset.act === 'view') return groupDetail(g.key);
      if (b.dataset.act === 'edit') return g.kind === 'sub' ? subForm(g.sub) : (g.user ? userForm(g.user) : null);
      b.disabled = true;
      try { if (g.kind === 'sub' && await subAction(b.dataset.act, g.sub)) reload(); } finally { b.disabled = false; }
    }));
    $('#cfg-body').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('button[data-act]'); if (!b) return;
      const c = cache.configs.find((x) => x.id === +b.dataset.id);
      if (await configAction(b.dataset.act, c)) reload();
    }));
  };

  /** Detail view of one group (Subscription or user). Re-reads data after every change so it never shows stale rows. */
  async function groupDetail(key) {
    const g = buildGroups().groups.find((x) => x.key === key);
    if (!g) { closeModal(); return; }
    const s = g.sub;
    openModal(g.kind === 'sub' ? `Subscription · ${g.title}` : `کانفیگ‌های ${g.title}`, `
      <div class="ud-stats">
        <div class="ud-stat"><span>وضعیت</span><strong>${s ? (!s.enabled ? 'غیرفعال' : s.last_error ? 'خطا' : 'فعال') : `${fa(g.configs.filter((c) => c.enabled).length)} فعال`}</strong><small class="trunc">${esc(s?.last_error || (s?.last_invalid_count ? `${fa(s.last_invalid_count)} لینک نامعتبر در آخرین دریافت` : s ? `آخرین دریافت: ${fa(s.last_count)} کانفیگ` : 'کانفیگ دستی'))}</small></div>
        <div class="ud-stat"><span>کانفیگ‌ها</span><strong>${fa(g.configs.length)}</strong><small>${fa(g.configs.filter((c) => !c.enabled).length)} غیرفعال</small></div>
        <div class="ud-stat"><span>آخرین به‌روزرسانی</span><strong>${s ? ago(s.last_fetch_at) : '—'}</strong><small>${s ? fmtDate(s.last_fetch_at) : 'کانفیگ واردشده'}</small></div>
        <div class="ud-stat"><span>تخصیص</span><strong class="trunc">${esc(g.scope.split(' · ')[0])}</strong><small class="trunc">${esc(s && s.scope === 'users' ? usernames(s.user_ids).join('، ') || '—' : g.scope.split(' · ')[1] || g.title)}</small></div>
      </div>
      ${g.url ? `<section class="ud-section"><header><h3>لینک Subscription</h3><span class="muted">آدرس واقعی ذخیره‌شده</span></header><div class="list-row">${copyField(g.url, 'کپی لینک')}</div></section>` : ''}
      <section class="ud-section"><header><h3>کانفیگ‌ها</h3><span class="muted">${fa(g.configs.length)} مورد · هر کدام جدا قابل مدیریت</span></header>
        <div id="group-configs">${g.configs.map(configRow).join('') || '<div class="list-empty">کانفیگی در این گروه نیست</div>'}</div>
      </section>
      ${s ? `<div class="form-actions"><button class="btn primary" id="sub-refresh">${ic('refresh')}به‌روزرسانی الان</button><button class="btn" id="sub-edit">ویرایش Subscription</button><span class="spacer"></span><button class="btn danger" id="sub-del">حذف</button></div>` : ''}
    `, null, { wide: true, noFocus: true });
    const again = async () => { await loadRefs(); groupDetail(key); };
    $('#group-configs').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('[data-cact]'); if (!b) return;
      const c = g.configs.find((x) => x.id === +b.closest('[data-cid]').dataset.cid);
      b.disabled = true;
      try { if (await configAction(b.dataset.cact, c)) { await again(); refreshUnderlying(); } } finally { b.disabled = false; }
    }));
    if (s) {
      $('#sub-refresh').addEventListener('click', guard(async (e) => { e.currentTarget.disabled = true; if (await subAction('refresh', s)) { await again(); refreshUnderlying(); } }));
      $('#sub-edit').addEventListener('click', () => subAction('edit', s));
      $('#sub-del').addEventListener('click', guard(async () => { if (await subAction('del', s)) reload(); }));
    }
  }
  /** Re-render the configs page behind an open modal without closing it. */
  function refreshUnderlying() { if (current === 'configs') guard(async () => { await pages.configs(); paint($('#page')); })(); }

  const assignFields = (c) => `
    <div class="form-section">تخصیص</div>
    <label>دامنه تخصیص<select name="scope">${Object.entries(SCOPE).map(([k, v]) => `<option value="${k}" ${(c?.scope || 'users') === k ? 'selected' : ''}>${v}</option>`).join('')}</select></label>
    <div class="full" data-scope="users"><div class="sub">کاربران</div><div class="checklist">${cache.users.map((u) => `<label><input type="checkbox" name="user_ids" value="${u.id}" ${c?.user_ids?.includes(u.id) ? 'checked' : ''}> ${esc(u.username)}</label>`).join('') || '<span class="muted">کاربری نیست</span>'}</div></div>
    <div class="full" data-scope="groups"><div class="sub">گروه‌ها</div><div class="checklist">${(Array.isArray(cache.groups) ? cache.groups : []).map((g) => `<label><input type="checkbox" name="group_ids" value="${g.id}" ${c?.group_ids?.includes(g.id) ? 'checked' : ''}> ${esc(g.name)}</label>`).join('') || '<span class="muted">گروهی نیست</span>'}</div></div>`;
  function bindScope(f) {
    const upd = () => $$('[data-scope]', f).forEach((el) => el.classList.toggle('hidden', el.dataset.scope !== f.scope.value));
    f.scope.addEventListener('change', upd); upd();
  }
  const assignBody = (f) => ({
    scope: f.scope.value,
    user_ids: $$('input[name=user_ids]:checked', f).map((x) => +x.value), group_ids: $$('input[name=group_ids]:checked', f).map((x) => +x.value),
  });

  function configForm(c) {
    const edit = !!c;
    openModal(edit ? `ویرایش ${c.name}` : 'کانفیگ جدید', `
      <form class="grid2">
        <div class="form-section">لینک</div>
        <label class="full">لینک کانفیگ <span class="muted">(vless / vmess / trojan / ss)</span><textarea name="link" required>${esc(c?.link)}</textarea></label>
        <div class="full actions"><button class="btn sm" type="button" id="validate-btn">بررسی لینک</button><span id="validate-out" class="muted"></span></div>
        <div class="form-section">جزئیات</div>
        <label>نام <span class="muted">(خالی = از لینک)</span><input name="name" value="${esc(c?.name)}"></label>
        <label>کشور / موقعیت<input name="country" value="${esc(c?.country)}"></label>
        <label>اولویت <span class="muted">(کمتر = مهم‌تر)</span><input name="priority" type="number" min="0" value="${c?.priority ?? 100}"></label>
        <label class="switch"><input type="checkbox" name="enabled" ${!c || c.enabled ? 'checked' : ''}> فعال</label>
        ${assignFields(c)}
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">${edit ? 'ذخیره' : 'افزودن'}</button></div>
      </form>`, async (f) => {
      const body = { link: f.link.value.trim(), country: f.country.value.trim(), priority: +f.priority.value || 0, enabled: f.enabled.checked, ...assignBody(f) };
      if (f.name.value.trim()) body.name = f.name.value.trim();
      await api(edit ? 'PUT' : 'POST', edit ? `/api/admin/configs/${c.id}` : '/api/admin/configs', body);
      closeModal(); toast('ذخیره شد'); reload();
    });
    const f = $('#modal-body form'); bindScope(f);
    $('#validate-btn').addEventListener('click', async () => {
      const out = $('#validate-out');
      try {
        const r = await api('POST', '/api/admin/configs/validate', { link: f.link.value.trim() });
        out.innerHTML = `<span class="badge ok">معتبر</span> <bdi class="mono">${esc(r.protocol)} · ${esc(r.address)}:${r.port} · ${esc(r.network)}/${esc(r.security)}</bdi>`;
        if (!f.name.value && r.name) f.name.value = r.name;
      } catch (e) { out.innerHTML = `<span class="badge bad">نامعتبر</span> ${esc(e.message)}`; }
    });
  }
  const subMsg = (r) => (r.ok
    ? `${r.total.toLocaleString('fa-IR')} کانفیگ · ${r.added.toLocaleString('fa-IR')} جدید · ${r.removed.toLocaleString('fa-IR')} حذف${r.invalid ? ` · ${r.invalid.toLocaleString('fa-IR')} نامعتبر` : ''}`
    : `دریافت نشد: ${r.error}`);
  function importForm() {
    openModal('افزودن لینک', `
      <form class="grid2">
        <div class="callout full">${ic('info')}<span>هر مورد در یک خط: <bdi class="mono">vless:// vmess:// trojan:// ss://</bdi> یا لینک Subscription <bdi class="mono">https://…</bdi>. هیچ API یا رمزی از پنل مبدأ لازم نیست؛ فقط خود کانفیگ ذخیره می‌شود.</span></div>
        <label class="full">متن یا لینک کانفیگ<textarea name="text" required placeholder="vless://...&#10;vmess://...&#10;trojan://...&#10;ss://...&#10;https://example.com/sub/..."></textarea></label>
        <div class="full actions"><button class="btn sm" type="button" id="import-check">بررسی</button><span class="muted" id="import-sum"></span></div>
        <div class="full" id="import-preview"></div>
        <div class="form-section">جزئیات</div>
        <label>نام <span class="muted">(اختیاری، فقط وقتی یک مورد است)</span><input name="name"></label>
        <label>کشور / موقعیت<input name="country"></label>
        <label>اولویت<input name="priority" type="number" min="0" value="100"></label>
        <label class="switch"><input type="checkbox" name="enabled" checked> فعال</label>
        ${assignFields({ scope: 'all' })}
        <p class="hint full">حجم و مصرف برای کانفیگ دستی اختیاری است؛ اگر اطلاعات مصرف نباشد، اپ «حجم نامشخص» نشان می‌دهد و اتصال فعال می‌ماند.</p>
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">ذخیره</button></div>
      </form>`, async (f) => {
      try {
        const r = await api('POST', '/api/admin/configs/import', { ...importBody(f), save: true });
        renderImport(r.items);
        const bad = r.items.filter((i) => !i.valid).length;
        toast(`${r.saved.configs.toLocaleString('fa-IR')} کانفیگ${r.saved.subscriptions ? ` و ${r.saved.subscriptions.toLocaleString('fa-IR')} Subscription` : ''} ذخیره شد${bad ? ` · ${bad.toLocaleString('fa-IR')} مورد نامعتبر رد شد` : ''}`, bad > 0);
        if (!bad) { closeModal(); reload(); }
      } catch (e) { if (e.data?.items) renderImport(e.data.items); throw e; }
    });
    const f = $('#modal-body form'); bindScope(f);
    $('#import-check').addEventListener('click', guard(async () => {
      if (!f.text.value.trim()) return;
      const r = await api('POST', '/api/admin/configs/import', { ...importBody(f), save: false });
      renderImport(r.items);
    }));
  }
  const importBody = (f) => {
    const b = { text: f.text.value, country: f.country.value.trim(), priority: +f.priority.value || 0, enabled: f.enabled.checked, ...assignBody(f) };
    delete b.server_id;
    if (f.name.value.trim()) b.name = f.name.value.trim();
    return b;
  };
  function renderImport(items) {
    const ok = items.filter((i) => i.valid).length;
    $('#import-sum').textContent = `${ok.toLocaleString('fa-IR')} معتبر · ${(items.length - ok).toLocaleString('fa-IR')} نامعتبر`;
    const row = (k, val) => (val || val === 0 ? `<span><span class="muted">${k}:</span> <bdi class="mono">${esc(val)}</bdi></span>` : '');
    $('#import-preview').innerHTML = `<div class="checklist import-list">${items.map((i) => `<div class="import-item">
      <div><span class="badge ${i.valid ? 'ok' : 'bad'}">${i.valid ? 'معتبر' : 'نامعتبر'}</span> <strong>${i.kind === 'subscription' ? 'Subscription' : esc(i.details?.name || i.details?.protocol || 'کانفیگ')}</strong> <span class="muted">· مورد ${i.index.toLocaleString('fa-IR')}</span></div>
      ${i.valid && i.kind === 'config' ? `<div class="kv">${row('پروتکل', i.details.protocol)}${row('سرور', i.details.address)}${row('پورت', i.details.port)}${row(i.details.credential_type, i.details.credential)}${row('Network', i.details.network)}${row('Security', i.details.security)}${row('SNI', i.details.sni)}${row('Flow', i.details.flow)}${row('Method', i.details.method)}${row('Path', i.details.path)}</div>` : ''}
      ${i.valid && i.kind === 'subscription' ? `<div class="kv">${row('آدرس', truncMid(i.input, 60))}${row('تعداد کانفیگ', i.count)}</div>` : ''}
      ${!i.valid ? `<div class="err-text">${esc(i.error)}</div><div class="mono muted trunc">${esc(i.input)}</div>` : ''}
    </div>`).join('')}</div>`;
  }
  function subForm(x) {
    const edit = !!x;
    openModal(edit ? `ویرایش ${x.name}` : 'افزودن Subscription', `
      <form class="grid2">
        <div class="callout full">${ic('info')}<span>پنل این لینک را دریافت می‌کند، کانفیگ‌ها را ذخیره می‌کند و اپ کاربر در به‌روزرسانی بعدی آن‌ها را می‌گیرد. اپ مستقیماً به آدرس Subscription وصل نمی‌شود.</span></div>
        <label>نام<input name="name" value="${esc(x?.name)}" required></label>
        <label>کشور / موقعیت<input name="country" value="${esc(x?.country)}"></label>
        <label class="full">آدرس Subscription<input name="url" class="ltr" required placeholder="https://sub.example.com:2096/sub/xxxx" value="${esc(x?.url)}"></label>
        <label>اولویت شروع<input name="priority" type="number" min="0" value="${x?.priority ?? 100}"></label>
        <label class="switch"><input type="checkbox" name="enabled" ${!x || x.enabled ? 'checked' : ''}> فعال</label>
        ${assignFields(x)}
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">${edit ? 'ذخیره و به‌روزرسانی' : 'افزودن و دریافت'}</button></div>
      </form>`, async (f) => {
      const body = { name: f.name.value.trim(), country: f.country.value.trim(), url: f.url.value.trim(), priority: +f.priority.value || 0, enabled: f.enabled.checked, ...assignBody(f) };
      delete body.server_id;
      const r = await api(edit ? 'PUT' : 'POST', edit ? `/api/admin/subscriptions/${x.id}` : '/api/admin/subscriptions', body);
      closeModal(); toast(subMsg(r.refresh), !r.refresh.ok); reload();
    });
    bindScope($('#modal-body form'));
  }
  function bulkForm() {
    openModal('افزودن گروهی کانفیگ', `
      <form class="grid2">
        <label class="full">هر لینک در یک خط<textarea name="links" required placeholder="vless://...&#10;vmess://...&#10;trojan://...&#10;ss://..."></textarea></label>
        <label>کشور / موقعیت<input name="country"></label>
        <label>اولویت شروع<input name="priority" type="number" min="0" value="100"></label>
        <label class="switch"><input type="checkbox" name="enabled" checked> فعال</label>
        <label class="switch"><input type="checkbox" name="atomic"> اگر لینک نامعتبر بود، هیچ‌کدام ثبت نشود</label>
        ${assignFields()}
        <div class="full" id="bulk-errors"></div>
        <p class="error full"></p>
        <div class="form-actions full"><button class="btn primary" type="submit">ثبت</button></div>
      </form>`, async (f) => {
      try {
        const r = await api('POST', '/api/admin/configs/bulk', { links: f.links.value, country: f.country.value.trim(), priority: +f.priority.value || 0, enabled: f.enabled.checked, atomic: f.atomic.checked, ...assignBody(f) });
        toast(`${r.created.length} کانفیگ ثبت شد${r.errors.length ? ` · ${r.errors.length} نامعتبر` : ''}`, r.errors.length > 0);
        if (r.errors.length) { showBulkErrors(r.errors); const bad = new Set(r.errors.map((e) => e.line)); f.links.value = f.links.value.split(/\r?\n/).map((l) => l.trim()).filter(Boolean).filter((_, i) => bad.has(i + 1)).join('\n'); }
        else { closeModal(); reload(); }
      } catch (e) { if (e.data?.errors) showBulkErrors(e.data.errors); throw e; }
    });
    bindScope($('#modal-body form'));
  }
  function showBulkErrors(errs) {
    $('#bulk-errors').innerHTML = `<div class="errlist"><strong>لینک‌های نامعتبر:</strong>${errs.map((e) => `<div>خط ${e.line.toLocaleString('fa-IR')}: <bdi class="mono">${esc(e.link)}…</bdi> — ${esc(e.error)}</div>`).join('')}</div>`;
  }

  // ------------------------------------------------------------- groups
  pages.groups = async () => {
    const { groups } = await api('GET', '/api/admin/groups');
    $('#page').innerHTML = `
      ${pageHead('گروه‌ها', 'گروه‌بندی کاربران برای تخصیص یکجای کانفیگ‌ها', `<button class="btn primary" id="add-group">${ic('plus')}گروه جدید</button>`)}
      <div class="table-wrap"><table class="compact"><thead><tr><th>نام گروه</th><th>تعداد کاربر</th><th class="actions">عملیات</th></tr></thead><tbody id="g-body">
      ${groups.map((g) => `<tr><td><div class="user-cell"><span class="act-ic">${ic('layers')}</span><strong>${esc(g.name)}</strong></div></td><td class="num">${fa(g.user_count)} کاربر</td><td class="actions"><div class="btn-group"><button class="btn sm ghost" data-act="edit" data-id="${g.id}">تغییر نام</button><button class="btn sm ghost" data-act="del" data-id="${g.id}">حذف</button></div></td></tr>`).join('') || '<tr><td colspan="3" class="empty">گروهی وجود ندارد</td></tr>'}
      </tbody></table></div>`;
    const form = (g) => openModal(g ? 'تغییر نام گروه' : 'گروه جدید', `<form><label>نام گروه<input name="name" value="${esc(g?.name)}" required></label><p class="error"></p><div class="form-actions"><button class="btn primary" type="submit">ذخیره</button></div></form>`, async (f) => {
      await api(g ? 'PUT' : 'POST', g ? `/api/admin/groups/${g.id}` : '/api/admin/groups', { name: f.name.value.trim() }); closeModal(); reload();
    });
    $('#add-group').addEventListener('click', () => form());
    $('#g-body').addEventListener('click', guard(async (e) => {
      const b = e.target.closest('button[data-act]'); if (!b) return;
      const g = groups.find((x) => x.id === +b.dataset.id);
      if (b.dataset.act === 'edit') form(g);
      if (b.dataset.act === 'del' && confirmBox(`گروه «${g.name}» حذف شود؟ کاربران آن بدون گروه می‌شوند.`)) { await api('DELETE', `/api/admin/groups/${g.id}`); reload(); }
    }));
  };

  pages.announcements = async () => {
    const [{ announcements }, { users }] = await Promise.all([
      api('GET', '/api/admin/announcements'),
      api('GET', '/api/admin/users')
    ]);
    const form = (a = {}) => `
      <form>
        <label>عنوان</label>
        <input name="title" maxlength="160" required value="${esc(a.title || '')}">
        <label>متن اطلاعیه</label>
        <textarea name="body" maxlength="5000" required rows="5">${esc(a.body || '')}</textarea>
        <label>مخاطبان</label>
        <select name="scope">
          <option value="all" ${a.scope !== 'users' ? 'selected' : ''}>همه کاربران</option>
          <option value="users" ${a.scope === 'users' ? 'selected' : ''}>کاربران انتخابی</option>
        </select>
        <div class="checklist">${users.map(u => `
          <label><input type="checkbox" name="user_ids" value="${u.id}" ${(a.user_ids || []).some(id => +id === +u.id) ? 'checked' : ''}>
          <span>${esc(u.username)}</span></label>`).join('')}</div>
        <label><input type="checkbox" name="enabled" ${Number(a.enabled) === 0 ? '' : 'checked'}> فعال باشد</label>
        <p class="error"></p>
        <div class="form-actions"><button class="btn primary" type="submit">ذخیره</button></div>
      </form>`;
    const edit = (a) => openModal(a ? 'ویرایش اطلاعیه' : 'اطلاعیه جدید', form(a), async f => {
      const scope = f.elements.scope.value;
      const user_ids = $$('input[name="user_ids"]:checked', f).map(x => +x.value);
      if (scope === 'users' && !user_ids.length) throw Error('حداقل یک کاربر انتخاب کنید');
      const data = {
        title: f.elements.title.value.trim(),
        body: f.elements.body.value.trim(),
        scope, user_ids, enabled: f.elements.enabled.checked
      };
      if (!data.title || !data.body) throw Error('عنوان و متن الزامی است');
      await api(a ? 'PUT' : 'POST', a ? `/api/admin/announcements/${a.id}` : '/api/admin/announcements', data);
      closeModal(); toast('اطلاعیه ذخیره شد'); reload();
    }, { wide: true });
    $('#page').innerHTML = `${pageHead('اطلاعیه‌ها', 'مدیریت اطلاعیه‌های عمومی و اختصاصی')}
      <div class="toolbar"><button class="btn primary" id="add-ann">اطلاعیه جدید</button></div>
      <div class="table-wrap"><table class="compact"><thead><tr><th>عنوان</th><th>مخاطب</th><th>وضعیت</th><th>عملیات</th></tr></thead><tbody>
      ${announcements.map(a => `<tr>
        <td><strong>${esc(a.title)}</strong><div class="sub-line">${esc(a.body)}</div></td>
        <td>${a.scope === 'all' ? 'همه کاربران' : 'کاربران انتخابی'}</td>
        <td>${a.enabled ? 'فعال' : 'غیرفعال'}</td>
        <td class="ann-actions-cell"><div class="ann-actions">
          <button type="button" class="btn ann-btn" data-edit="${a.id}">ویرایش</button>
          <button type="button" class="btn ann-btn" data-toggle="${a.id}">${a.enabled ? 'غیرفعال‌کردن' : 'فعال‌کردن'}</button>
          <button type="button" class="btn danger ann-btn" data-del="${a.id}">حذف</button>
        </div></td>
      </tr>`).join('') || '<tr><td colspan="4" class="empty">اطلاعیه‌ای ثبت نشده</td></tr>'}
      </tbody></table></div>`;
    $('#add-ann').onclick = () => edit();
    $$('[data-edit]', $('#page')).forEach(b => b.onclick = () => edit(announcements.find(a => a.id === +b.dataset.edit)));
    $$('[data-toggle]', $('#page')).forEach(b => b.onclick = async () => {
      const a = announcements.find(x => x.id === +b.dataset.toggle);
      await api('PUT', `/api/admin/announcements/${a.id}`, { enabled: !a.enabled });
      toast('وضعیت تغییر کرد'); reload();
    });
    $$('[data-del]', $('#page')).forEach(b => b.onclick = async () => {
      const a = announcements.find(x => x.id === +b.dataset.del);
      if (confirmBox(`اطلاعیه «${a.title}» حذف شود؟`)) {
        await api('DELETE', `/api/admin/announcements/${a.id}`);
        toast('اطلاعیه حذف شد'); reload();
      }
    });
  };

  // -------------------------------------------------------------- audit
  pages.audit = async () => {
    const { logs } = await api('GET', '/api/admin/audit?limit=200');
    $('#page').innerHTML = `${pageHead('رویدادها', 'آخرین ۲۰۰ عملیات مدیریتی و سیستمی')}
      <div class="table-wrap"><table class="compact"><thead><tr><th>زمان</th><th>انجام‌دهنده</th><th>عملیات</th><th>هدف</th><th>جزئیات</th><th>IP</th></tr></thead><tbody>
      ${logs.map((l) => `<tr><td class="num">${fmtDate(l.created_at)}</td><td><bdi class="mono">${esc(l.actor)}</bdi></td><td>${esc(ACTIONS[l.action] || '')}<span class="sub-line"><bdi class="mono">${esc(l.action)}</bdi></span></td><td><bdi class="mono">${esc(l.target || '—')}</bdi></td><td class="cell-trunc"><bdi class="mono trunc" title="${esc(l.details || '')}">${esc(l.details || '—')}</bdi></td><td><bdi class="mono">${esc(l.ip || '—')}</bdi></td></tr>`).join('') || '<tr><td colspan="6" class="empty">رویدادی نیست</td></tr>'}
      </tbody></table></div>`;
  };

  // ----------------------------------------------------------- settings
  // ---------------------------------------------------------- Free Access
  pages['free-access'] = async () => {
    const r = await api('GET', '/api/admin/free-access');
    const s = r.settings || {};
    $('#page').innerHTML = `
      ${pageHead('دسترسی رایگان', 'مدیریت لینک اشتراک و ثبت‌نام خودکار')}
      <div class="card card-pad section">
        <div class="section-head"><div><h3 class="m0">تنظیمات ثبت‌نام</h3><div class="hint">ثبت‌نام عمومی تا زمان آماده‌بودن مخزن خاموش بماند.</div></div>${badge(s.enabled ? 'ثبت‌نام فعال' : 'ثبت‌نام غیرفعال', s.enabled ? 'ok' : 'warn')}</div>
        <form id="fa-settings" class="form-grid">
          <label class="check-row"><input type="checkbox" name="enabled" ${s.enabled ? 'checked' : ''}> فعال‌سازی ثبت‌نام عمومی رایگان</label>
          <label>مدت اعتبار (روز)<input type="number" name="days" min="1" max="36500" value="${esc(s.days ?? 7)}" required></label>
          <label>حجم هدف (GB)<input type="number" name="quota_gb" min="0" max="1000000" step="0.1" value="${esc(s.quota_gb ?? 5)}" required></label>
          <div class="hint fa-full">توجه: لینک‌های مستقل فعلاً مصرف را به XNET گزارش نمی‌کنند؛ بنابراین مدت اعتبار اعمال می‌شود، اما حجم تا اتصال منبع آمار، قطع خودکار ندارد.</div>
          <div class="form-actions fa-full"><button class="btn primary" type="submit">ذخیره تنظیمات</button></div>
          <p class="error fa-full" id="fa-settings-error"></p>
        </form>
      </div>
      <div class="card card-pad section">
        <div class="section-head"><div><h3 class="m0">منابع اشتراک رایگان</h3><div class="hint">فقط لینک Subscription مدیریت می‌شود؛ کانفیگ‌های معتبر آن خودکار دریافت و هر ۳۰ دقیقه همگام‌سازی می‌شوند.</div></div></div>
        <form id="fa-source-add" class="form-grid">
          <label>نام منبع<input name="name" maxlength="100" placeholder="مثلاً Free Subscription" required></label>
          <label class="fa-full">لینک اشتراک HTTPS<input name="url" type="url" maxlength="2048" placeholder="https://example.com/sub/..." required></label>
          <div class="form-actions"><button class="btn primary" type="submit">افزودن و دریافت اشتراک</button></div>
          <p class="error fa-full" id="fa-source-error"></p>
        </form>
        <div id="fa-source-body" class="fa-source-list"><div class="fa-source-empty">در حال دریافت منابع…</div></div>
      </div>
      <div class="card card-pad section">
        <div class="section-head"><div><h3 class="m0">کاربران ثبت‌نام‌شده رایگان</h3><div class="hint">حداکثر ۵۰۰ تخصیص اخیر؛ حذف کانفیگ از مخزن، لینک کاربران قبلی را حذف نمی‌کند.</div></div><span class="muted">${fa((r.users || []).length)} کاربر</span></div>
        <div class="table-wrap"><table class="compact"><thead><tr><th>کاربر</th><th>کانفیگ تخصیص‌یافته</th><th>تاریخ ثبت‌نام</th><th>انقضا</th><th>وضعیت</th></tr></thead><tbody>
          ${(r.users || []).map(u => `<tr><td><strong>${esc(u.username)}</strong><span class="sub-line">#${u.id}</span></td><td>${esc(u.config_name)} <span class="sub-line">#${u.config_id}</span></td><td>${fmtDay(u.assigned_at)}</td><td>${fmtDay(u.expires_at)}</td><td>${u.status === 'blocked' ? badge('مسدود','warn') : (u.expires_at <= Date.now() ? badge('منقضی','') : badge('فعال','ok'))}</td></tr>`).join('') || '<tr><td colspan="5" class="empty">هنوز کاربری از مسیر رایگان ثبت‌نام نکرده است.</td></tr>'}
        </tbody></table></div>
      </div>`;

    $('#fa-settings').addEventListener('submit', guard(async (e) => {
      e.preventDefault(); const f=e.currentTarget;
      try { await api('PUT','/api/admin/free-access/settings',{enabled:f.enabled.checked,days:Number(f.days.value),quota_gb:Number(f.quota_gb.value)}); toast('تنظیمات ذخیره شد'); reload(); }
      catch(err) { $('#fa-settings-error').textContent=err.message; }
    }));
    const sourceData = await api('GET','/api/admin/free-access/sources');
    const sources = sourceData.sources || [];
    $('#fa-source-add').hidden = sources.length > 0;
    $('#fa-source-body').innerHTML = sources.map(x => `
      <article class="fa-source-card" data-id="${x.id}">
        <div class="fa-source-card-head">
          <div class="fa-source-name"><strong>${esc(x.name)}</strong><span>شناسه منبع #${x.id}</span></div>
          ${badge(x.enabled ? 'فعال' : 'غیرفعال', x.enabled ? 'ok' : 'warn')}
        </div>
        ${x.last_error ? `<div class="fa-source-error">${esc(x.last_error)}</div>` : ''}
        <label class="fa-source-link">لینک Subscription
          <input class="fa-source-url ltr" type="url" value="${esc(x.url || '')}" maxlength="2048" aria-label="لینک Subscription">
        </label>
        <div class="fa-source-meta">
          <div><span>کانفیگ معتبر</span><strong>${fa(x.config_count)}</strong></div>
          <div><span>آخرین بررسی</span><strong>${x.last_sync_at ? fmtDate(x.last_sync_at) : '—'}</strong></div>
          <div><span>آخرین همگام‌سازی موفق</span><strong>${x.last_success_at ? fmtDate(x.last_success_at) : '—'}</strong></div>
        </div>
        <div class="fa-source-actions">
          <button type="button" class="btn sm primary-soft" data-source-act="save">ذخیره لینک</button>
          <button type="button" class="btn sm ghost" data-source-act="sync">همگام‌سازی</button>
          <button type="button" class="btn sm ghost" data-source-act="toggle" data-enabled="${x.enabled ? '0':'1'}">${x.enabled ? 'توقف منبع' : 'فعال‌سازی'}</button>
          <button type="button" class="btn sm danger" data-source-act="delete">حذف منبع</button>
        </div>
      </article>`).join('') || '<div class="fa-source-empty">هنوز منبع اشتراکی ثبت نشده است.</div>';
    $('#fa-source-add').addEventListener('submit', guard(async e => {
      e.preventDefault(); const f=e.currentTarget;
      try { const result=await api('POST','/api/admin/free-access/sources',{name:f.name.value.trim(),url:f.url.value.trim()}); toast(`اشتراک دریافت شد؛ ${result.count} کانفیگ استخراج شد`); reload(); }
      catch(err) { $('#fa-source-error').textContent=err.message; }
    }));
    $('#fa-source-body').addEventListener('click',guard(async e=>{
      const b=e.target.closest('button[data-source-act]'); if(!b) return;
      const tr=b.closest('[data-id]'), id=Number(tr.dataset.id), act=b.dataset.sourceAct;
      if(act==='save') {
        const url = tr.querySelector('.fa-source-url').value.trim();
        await api('PUT',`/api/admin/free-access/sources/${id}`,{url});
        toast('لینک ذخیره شد و اشتراک همگام‌سازی شد');
      }
      if(act==='sync') { const r=await api('POST',`/api/admin/free-access/sources/${id}/sync`,{}); toast(`${r.count} کانفیگ معتبر همگام شد`); }
      if(act==='toggle') await api('PUT',`/api/admin/free-access/sources/${id}`,{enabled:b.dataset.enabled==='1'});
      if(act==='delete') {
        if(!confirm('منبع اشتراک حذف شود؟')) return;
        await api('DELETE',`/api/admin/free-access/sources/${id}`,{});
        toast('منبع حذف شد');
      }
      reload();
    }));
  };

  pages.settings = async () => {
    const r = await api('GET', '/api/admin/settings');
    const s = r.settings || {};
    let purchase = { plans: [], custom_durations: [] };
    try { purchase = await api('GET', '/api/admin/purchase-plans'); } catch {}
    const planRowHtml = (pl = {}) => {
      const months = pl.duration_days && pl.duration_days % 30 === 0;
      const durationValue = months ? pl.duration_days / 30 : (pl.duration_days || 30);
      return `<div class="purchase-plan-row" data-plan-row data-plan-id="${esc(pl.id || '')}">
        <label>نام اشتراک<input data-plan-field="name" value="${esc(pl.name || pl.title_fa || '')}" maxlength="80" placeholder="مثلاً ویژه ۱ ماهه"></label>
        <label>حجم (گیگ)<input data-plan-field="quota_gb" type="number" min="1" max="100000" step="1" value="${esc(pl.quota_gb ?? 20)}" ${pl.unlimited ? 'disabled' : ''}></label>
        <label>مدت<input data-plan-field="duration_value" type="number" min="0.1" max="3650" step="0.1" value="${esc(durationValue)}"></label>
        <label>واحد مدت<select data-plan-field="duration_unit"><option value="months" ${months ? 'selected' : ''}>ماه</option><option value="days" ${months ? '' : 'selected'}>روز</option></select></label>
        <label>قیمت (تومان)<input data-plan-field="price_toman" type="number" min="0" max="1000000000000" step="1" value="${esc(pl.price_toman ?? 0)}"></label>
        <label>ترتیب نمایش<input data-plan-field="sort_order" type="number" min="-10000" max="10000" step="1" value="${esc(pl.sort_order ?? 0)}"></label>
        <label class="purchase-check"><input data-plan-field="active" type="checkbox" ${pl.active === false ? '' : 'checked'}> فعال در اپ</label>
        <label class="purchase-check"><input data-plan-field="unlimited" type="checkbox" ${pl.unlimited ? 'checked' : ''}> نامحدود</label>
        <button class="btn danger sm" type="button" data-delete-plan>حذف پلن</button>
      </div>`;
    };
    const durationRowHtml = (d = {}) => `<div class="custom-duration-row" data-duration-row>
        <label>مدت (روز)<input data-duration-field="duration_days" type="number" min="1" max="3650" step="1" value="${esc(d.duration_days || 30)}"></label>
        <label>ضریب قیمت (درصد)<input data-duration-field="multiplier_percent" type="number" min="1" max="10000" step="1" value="${esc(d.multiplier_percent || 100)}"></label>
        <label>ترتیب<input data-duration-field="sort_order" type="number" min="-10000" max="10000" step="1" value="${esc(d.sort_order ?? 0)}"></label>
        <label class="purchase-check"><input data-duration-field="active" type="checkbox" ${d.active === false ? '' : 'checked'}> فعال</label>
        <button class="btn danger sm" type="button" data-delete-duration>حذف مدت</button>
      </div>`;
    const plansHtml = (purchase.plans || []).map(planRowHtml).join('');
    const durationsHtml = (purchase.custom_durations || []).map(durationRowHtml).join('');

    const checked = (v) => v ? 'checked' : '';

    $('#page').innerHTML = `${pageHead('تنظیمات', 'یک بخش را انتخاب کن؛ فقط همان بخش نمایش داده می‌شود')}
      <section class="settings-tools card card-pad">
        <div class="settings-tools-top">
          <div><strong>بخش تنظیمات</strong><p class="hint">روی هر گزینه بزن تا فقط همان بخش باز شود.</p></div>
          <input id="settings-search" type="search" placeholder="جست‌وجو در تنظیمات…" aria-label="جست‌وجو در تنظیمات">
        </div>
        <div class="settings-menu" role="tablist" aria-label="بخش‌های تنظیمات">
          <button class="settings-menu-item is-active" type="button" role="tab" aria-selected="true" aria-controls="runtime-settings-form" data-settings-tab="runtime-settings-form">امنیت و ورود</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="subscription-settings-form" data-settings-tab="subscription-settings-form">اشتراک‌ها</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="sync-settings-form" data-settings-tab="sync-settings-form">به‌روزرسانی اشتراک‌ها</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="system-settings-form" data-settings-tab="system-settings-form">سیستم</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="purchase-settings-form" data-settings-tab="purchase-settings-form">خرید و پرداخت</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="app-update-settings-form" data-settings-tab="app-update-settings-form">بروزرسانی اپ</button>
          <button class="settings-menu-item" type="button" role="tab" aria-selected="false" aria-controls="pw-form" data-settings-tab="pw-form">حساب مدیر</button>
          <button class="settings-menu-item" type="button" data-open-page="pasarguard">PasarGuard</button>
          <button class="settings-menu-item" type="button" data-open-page="guard">Guard</button>
          <button class="settings-menu-item" type="button" data-open-page="monitoring">مانیتورینگ VPS</button>
        </div>
      </section>
      <p id="settings-no-results" class="hint hidden">موردی با این عبارت پیدا نشد.</p>
      <div class="settings-grid">

        <form class="card card-pad settings-panel" id="runtime-settings-form" role="tabpanel" data-settings-panel>
          <div class="section-head">
            <div>
              <h3 class="m0">تنظیمات نشست و امنیت</h3>
              <div class="hint">مدیریت اعتبار ورود و محدودیت تلاش‌های ناموفق</div>
            </div>
          </div>

          <div class="form-grid">
            <label>
              اعتبار Token کاربر (ساعت)
              <input name="user_token_ttl_hours" type="number" min="1" max="87600"
                value="${esc(s.user_token_ttl_hours)}" required>
            </label>

            <label>
              اعتبار Token مدیر (ساعت)
              <input name="admin_token_ttl_hours" type="number" min="1" max="87600"
                value="${esc(s.admin_token_ttl_hours)}" required>
            </label>

            <label>
              حداکثر تلاش ورود
              <input name="login_max_attempts" type="number" min="1" max="1000"
                value="${esc(s.login_max_attempts)}" required>
            </label>

            <label>
              بازه محدودیت ورود (دقیقه)
              <input name="login_window_minutes" type="number" min="1" max="1440"
                value="${esc(s.login_window_minutes)}" required>
            </label>
          </div>
        </form>

        <form class="card card-pad settings-panel" id="subscription-settings-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head">
            <div>
              <h3 class="m0">تنظیمات اشتراک</h3>
              <div class="hint">مقادیر پیش‌فرض هنگام ساخت کاربر جدید</div>
            </div>
          </div>

          <div class="form-grid">
            <label>
              حجم پیش‌فرض کاربر (GB)
              <input name="default_quota_gb" type="number" min="0" max="1000000"
                value="${esc(s.default_quota_gb)}" required>
              <span class="hint">۰ یعنی نامحدود</span>
            </label>

            <label>
              مدت پیش‌فرض اشتراک (روز)
              <input name="default_subscription_days" type="number" min="0" max="36500"
                value="${esc(s.default_subscription_days)}" required>
              <span class="hint">۰ یعنی بدون تاریخ انقضا</span>
            </label>
          </div>
        </form>

        <form class="card card-pad settings-panel" id="sync-settings-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head">
            <div>
              <h3 class="m0">به‌روزرسانی اشتراک‌ها</h3>
              <div class="hint">کنترل به‌روزرسانی خودکار لینک‌های Subscription</div>
            </div>
          </div>

          <label class="toggle-row">
            <input name="sync_enabled" type="checkbox" ${checked(s.sync_enabled)}>
            <span>
              <strong>فعال بودن به‌روزرسانی خودکار</strong>
              <small>به‌روزرسانی خودکار اشتراک‌های ثبت‌شده</small>
            </span>
          </label>

          <div class="form-grid">
            <label>
              Refresh اشتراک‌ها (دقیقه)
              <input name="subscription_refresh_minutes" type="number" min="1" max="43200"
                value="${esc(s.subscription_refresh_minutes)}" required>
            </label>
          </div>
        </form>

        <form class="card card-pad settings-panel" id="system-settings-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head">
            <div>
              <h3 class="m0">سیستم</h3>
              <div class="hint">آدرس عمومی سرویس اشتراک</div>
            </div>
          </div>

          <label>
            Public URL
            <input name="public_url" class="ltr" type="url"
              value="${esc(s.public_url || '')}"
              placeholder="https://core.xnetify.ir">
            <span class="hint">برای ساخت لینک عمومی اشتراک‌ها استفاده می‌شود.</span>
          </label>
        </form>



        <form class="card card-pad settings-panel" id="purchase-settings-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head"><div>
            <h3 class="m0">خرید و پرداخت کارت‌به‌کارت</h3>
            <div class="hint">پلن‌ها در اپ نمایش داده می‌شوند؛ مشتری رسید را برای پشتیبانی می‌فرستد و فعال‌سازی دستی است.</div>
          </div></div>
          <div class="form-grid">
            <label>قیمت هر گیگ (تومان)
              <input name="price_per_gb_toman" type="number" min="1" max="10000000" step="1" value="${esc(s.price_per_gb_toman ?? 15000)}" required>
            </label>
            <label>شماره کارت
              <input name="payment_card_number" class="ltr" inputmode="numeric" autocomplete="off" maxlength="19" value="${esc(s.payment_card_number || '')}" placeholder="۱۶ رقم">
              <span class="hint">فقط در صفحه خرید اپ به مشتری نشان داده می‌شود.</span>
            </label>
            <label>نام صاحب کارت
              <input name="payment_card_holder" value="${esc(s.payment_card_holder || '')}" placeholder="نام و نام خانوادگی">
            </label>
            <label>آیدی تلگرام پشتیبانی
              <input name="support_telegram" class="ltr" value="${esc(s.support_telegram || '@rahmani208')}">
            </label>
          </div>
          <div class="purchase-editor">
            <div class="purchase-editor-head"><div><strong>پلن‌های اشتراک</strong><div class="hint">نام، حجم، مدت، قیمت، فعال‌بودن و ترتیب هر پلن را تغییر بده؛ بعد از ذخیره، اپ همان‌ها را نشان می‌دهد.</div></div>
            <button class="btn sm" type="button" id="add-purchase-plan">افزودن پلن</button></div>
            <div id="purchase-plan-rows">${plansHtml}</div>
            <div class="purchase-editor-head"><div><strong>قیمت مدت حجم دلخواه</strong><div class="hint">فرمول: حجم × قیمت هر گیگ × ضریب مدت. مثلاً ضریب ۲۰۰٪ یعنی دو برابر قیمت یک‌ماهه.</div></div>
            <button class="btn sm" type="button" id="add-custom-duration">افزودن مدت</button></div>
            <div id="custom-duration-rows">${durationsHtml}</div>
            <p class="error" id="purchase-plans-error"></p>
            <div class="form-actions"><button class="btn primary" type="button" id="save-purchase-plans">ذخیره پلن‌ها و قیمت مدت</button></div>
            <div class="hint">دکمه «ذخیره تنظیمات» قیمت هر گیگ و کارت را ذخیره می‌کند؛ پلن‌ها با دکمه بالا ذخیره می‌شوند.</div>
          </div>
        </form>

        <form class="card card-pad settings-panel" id="app-update-settings-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head"><div>
            <h3 class="m0">بروزرسانی خودِ اپ</h3>
            <div class="hint">این بخش با بروزرسانی کانفیگ فرق دارد. اپ نسخه نصب‌شده را با این اطلاعات مقایسه می‌کند؛ اگر نسخه جدیدتر باشد، APK مناسب گوشی را دانلود، بررسی و نصب می‌کند.</div>
          </div></div>
          <div class="form-grid">
            <label>آخرین نسخه<input name="app_latest_version" class="ltr" value="${esc(s.app_latest_version || '')}" placeholder="4.3.2"></label>
            <label>کد نسخه<input name="app_latest_version_code" type="number" min="0" step="1" value="${esc(s.app_latest_version_code ?? 0)}"></label>
            <label>لینک مستقیم APK عمومی (HTTPS)<input name="app_update_universal_url" class="ltr" type="url" value="${esc(s.app_update_universal_url || '')}" placeholder="https://.../XNET-Stable-4.3.2.apk"></label>
            <label>لینک مستقیم APK سبک arm64 (HTTPS)<input name="app_update_lite_url" class="ltr" type="url" value="${esc(s.app_update_lite_url || '')}" placeholder="https://.../XNET-Lite-arm64-4.3.2.apk"></label>
            <label>SHA-256 عمومی<input name="app_update_universal_sha256" class="ltr" maxlength="64" value="${esc(s.app_update_universal_sha256 || '')}"></label>
            <label>SHA-256 سبک<input name="app_update_lite_sha256" class="ltr" maxlength="64" value="${esc(s.app_update_lite_sha256 || '')}"></label>
            <label>حجم عمومی (بایت)<input name="app_update_universal_size_bytes" type="number" min="0" step="1" value="${esc(s.app_update_universal_size_bytes ?? 0)}"></label>
            <label>حجم سبک (بایت)<input name="app_update_lite_size_bytes" type="number" min="0" step="1" value="${esc(s.app_update_lite_size_bytes ?? 0)}"></label>
            <label>توضیح بروزرسانی<input name="app_update_notes" maxlength="1000" value="${esc(s.app_update_notes || '')}" placeholder="مثلاً بهبود سرعت و پایداری"></label>
            <label class="toggle-row"><input name="app_update_mandatory" type="checkbox" ${checked(s.app_update_mandatory)}><span><strong>بروزرسانی اجباری</strong><small>فقط وقتی واقعاً لازم است فعال شود</small></span></label>
          </div>
          <p class="hint">تا وقتی لینک مستقیم APK وارد نشود، اپ نسخه جدید را نشان می‌دهد ولی برای دانلود به کانال راهنمایی می‌کند.</p>
        </form>

        <form class="card card-pad settings-panel" id="pw-form" role="tabpanel" data-settings-panel hidden>
          <div class="section-head">
            <div>
              <h3 class="m0">حساب مدیر</h3>
              <div class="hint">تغییر رمز ورود به پنل مدیریت</div>
            </div>
          </div>

          <label>
            رمز فعلی
            <input name="current" class="ltr" type="password"
              required autocomplete="current-password">
          </label>

          <label>
            رمز جدید
            <input name="next" class="ltr" type="password"
              minlength="10" required autocomplete="new-password">
            <span class="hint">حداقل ۱۰ کاراکتر</span>
          </label>

          <p class="error"></p>
          <div class="form-actions">
            <button class="btn" type="submit">تغییر رمز مدیر</button>
          </div>
        </form>

      </div>

      <div class="card card-pad settings-save-bar">
        <p class="error" id="settings-error"></p>
        <button class="btn primary" id="save-settings" type="button">ذخیره تنظیمات</button>
      </div>`;

    const settingsSearch = $('#settings-search');
    const settingsTabs = $$('[data-settings-tab]');
    const settingsPanels = $$('[data-settings-panel]');
    const settingsSaveBar = $('.settings-save-bar');
    let activeSettingsPanel = 'runtime-settings-form';
    const showSettingsPanel = (id) => {
      activeSettingsPanel = id;
      settingsPanels.forEach((panel) => { panel.hidden = panel.id !== id; });
      settingsTabs.forEach((button) => {
        const active = button.dataset.settingsTab === id;
        button.classList.toggle('is-active', active);
        button.setAttribute('aria-selected', String(active));
      });
      if (settingsSaveBar) settingsSaveBar.hidden = id === 'pw-form';
      $('#settings-no-results')?.classList.add('hidden');
    };
    settingsTabs.forEach((button) => button.addEventListener('click', () => {
      if (settingsSearch) settingsSearch.value = '';
      settingsTabs.forEach((tab) => { tab.hidden = false; });
      showSettingsPanel(button.dataset.settingsTab);
    }));
    settingsSearch?.addEventListener('input', () => {
      const query = settingsSearch.value.trim().toLocaleLowerCase();
      if (!query) {
        settingsTabs.forEach((tab) => { tab.hidden = false; });
        showSettingsPanel(activeSettingsPanel);
        return;
      }
      const matches = settingsPanels.filter((panel) => {
        const haystack = `${panel.innerText} ${[...panel.querySelectorAll('input[name]')].map((x) => x.name).join(' ')}`.toLocaleLowerCase();
        return haystack.includes(query);
      });
      const matchIds = new Set(matches.map((panel) => panel.id));
      settingsTabs.forEach((tab) => { tab.hidden = !matchIds.has(tab.dataset.settingsTab); });
      if (matches.length) {
        showSettingsPanel(matches[0].id);
      } else {
        settingsPanels.forEach((panel) => { panel.hidden = true; });
        if (settingsSaveBar) settingsSaveBar.hidden = true;
        $('#settings-no-results')?.classList.remove('hidden');
      }
    });
    showSettingsPanel(activeSettingsPanel);
    $$('[data-open-page]').forEach((button) => button.addEventListener('click', () => go(button.dataset.openPage)));

    const forms = [
      '#runtime-settings-form',
      '#subscription-settings-form',
      '#sync-settings-form',
      '#system-settings-form',
      '#purchase-settings-form',
      '#app-update-settings-form',
    ];

    const collect = () => {
      const out = {};

      for (const selector of forms) {
        const form = $(selector);
        if (!form) continue;

        for (const input of $$('input[name]', form)) {
          if (input.type === 'checkbox') {
            out[input.name] = input.checked;
          } else if (input.type === 'number') {
            out[input.name] = Number(input.value);
          } else {
            out[input.name] = input.value.trim();
          }
        }
      }

      return out;
    };

    $('#save-settings').addEventListener('click', async () => {
      const saveButton = $('#save-settings');
      const error = $('#settings-error');
      error.textContent = '';

      try {
        saveButton.disabled = true;
        saveButton.textContent = 'در حال ذخیره…';
        await api('PUT', '/api/admin/settings', collect());
        toast('تنظیمات با موفقیت ذخیره شد');
        saveButton.textContent = 'ذخیره شد ✓';
      } catch (err) {
        error.textContent = err.message;
        saveButton.textContent = 'ذخیره تنظیمات';
      } finally {
        saveButton.disabled = false;
        if (saveButton.textContent === 'ذخیره شد ✓') {
          window.setTimeout(() => { if (saveButton.isConnected) saveButton.textContent = 'ذخیره تنظیمات'; }, 1800);
        }
      }
    });


    const purchaseForm = $('#purchase-settings-form');
    purchaseForm?.addEventListener('click', (e) => {
      const deletePlan = e.target.closest('[data-delete-plan]');
      if (deletePlan) { if (confirm('این پلن حذف شود؟')) deletePlan.closest('[data-plan-row]')?.remove(); return; }
      const deleteDuration = e.target.closest('[data-delete-duration]');
      if (deleteDuration) { if (confirm('این مدت حذف شود؟')) deleteDuration.closest('[data-duration-row]')?.remove(); }
    });
    purchaseForm?.addEventListener('change', (e) => {
      if (e.target.matches('[data-plan-field="unlimited"]')) {
        const quota = e.target.closest('[data-plan-row]')?.querySelector('[data-plan-field="quota_gb"]');
        if (quota) quota.disabled = e.target.checked;
      }
    });
    $('#add-purchase-plan')?.addEventListener('click', () => {
      const rows = $$('[data-plan-row]', purchaseForm);
      $('#purchase-plan-rows').insertAdjacentHTML('beforeend', planRowHtml({
        name: 'پلن جدید', quota_gb: 20, duration_days: 30, price_toman: 300000,
        active: true, sort_order: (rows.length + 1) * 10,
      }));
    });
    $('#add-custom-duration')?.addEventListener('click', () => {
      const rows = $$('[data-duration-row]', purchaseForm);
      $('#custom-duration-rows').insertAdjacentHTML('beforeend', durationRowHtml({
        duration_days: 30, multiplier_percent: 100, active: true, sort_order: (rows.length + 1) * 10,
      }));
    });
    $('#save-purchase-plans')?.addEventListener('click', async () => {
      const button = $('#save-purchase-plans');
      const error = $('#purchase-plans-error');
      error.textContent = '';
      const field = (row, name) => row.querySelector(`[data-plan-field="${name}"]`);
      const plans = $$('[data-plan-row]', purchaseForm).map((row) => {
        const durationValue = Number(field(row, 'duration_value').value);
        const unit = field(row, 'duration_unit').value;
        return {
          id: row.dataset.planId || undefined,
          name: field(row, 'name').value.trim(),
          quota_gb: field(row, 'unlimited').checked ? null : Number(field(row, 'quota_gb').value),
          duration_days: unit === 'months' ? Math.round(durationValue * 30) : Math.round(durationValue),
          price_toman: Number(field(row, 'price_toman').value),
          sort_order: Number(field(row, 'sort_order').value),
          active: field(row, 'active').checked,
          unlimited: field(row, 'unlimited').checked,
        };
      });
      const custom_durations = $$('[data-duration-row]', purchaseForm).map((row) => {
        const dField = (name) => row.querySelector(`[data-duration-field="${name}"]`);
        return {
          duration_days: Number(dField('duration_days').value),
          multiplier_percent: Number(dField('multiplier_percent').value),
          sort_order: Number(dField('sort_order').value),
          active: dField('active').checked,
        };
      });
      try {
        button.disabled = true;
        button.textContent = 'در حال ذخیره…';
        const saved = await api('PUT', '/api/admin/purchase-plans', { plans, custom_durations });
        $('#purchase-plan-rows').innerHTML = (saved.plans || []).map(planRowHtml).join('');
        $('#custom-duration-rows').innerHTML = (saved.custom_durations || []).map(durationRowHtml).join('');
        toast('پلن‌ها ذخیره شدند و در اپ به‌روز می‌شوند');
        button.textContent = 'ذخیره شد ✓';
        window.setTimeout(() => { if (button.isConnected) button.textContent = 'ذخیره پلن‌ها و قیمت مدت'; }, 1800);
      } catch (err) {
        error.textContent = err.message;
        button.textContent = 'ذخیره پلن‌ها و قیمت مدت';
      } finally { button.disabled = false; }
    });

    $('#pw-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      const f = e.target;

      try {
        await api('POST', '/api/admin/password', {
          current_password: f.current.value,
          new_password: f.next.value,
        });

        toast('رمز تغییر کرد؛ دوباره وارد شوید');
        showLogin();
      } catch (err) {
        f.querySelector('.error').textContent = err.message;
      }
    });
  };
  // --------------------------------------------------------- PasarGuard
  pages.pasarguard = async () => {
    $('#page').innerHTML = `${pageHead('PasarGuard', 'مدیریت منبع آمار و نگاشت دستی حساب‌ها')}
        <section class="card card-pad" id="pasarguard-settings-form">
          <div class="section-head">
            <div>
              <h3 class="m0">PasarGuard</h3>
              <div class="hint">دریافت آمار فقط برای حساب‌هایی که دستی نگاشت می‌شوند؛ بدون تغییر اتصال VPN</div>
            </div>
            <button class="btn" id="pg-refresh" type="button">بروزرسانی</button>
          </div>
          <div id="pg-status" class="hint">در حال بررسی وضعیت...</div>
          <form id="pg-config-form">
            <label>آدرس پایه PasarGuard
              <input name="base_url" class="ltr" type="url"
                placeholder="https://example.com" required>
            </label>
            <label>کلید API
              <input name="api_key" class="ltr" type="password"
                autocomplete="new-password" placeholder="برای حفظ کلید فعلی خالی بگذارید">
              <span class="hint">کلید ذخیره‌شده نمایش داده نمی‌شود. کلید جدید فقط در صورت نیاز وارد شود.</span>
            </label>
            <p class="error" id="pg-config-error"></p>
            <div class="form-actions">
              <button class="btn primary" type="submit">بررسی اتصال و ذخیره</button>
            </div>
          </form>
          <div class="divider"></div>
          <h3>نگاشت دستی حساب‌ها</h3>
          <p class="hint">هیچ حسابی خودکار متصل نمی‌شود. قبل از ذخیره، نام کاربر XNET و شناسه حساب خارجی را دقیق بررسی کنید.</p>
          <div class="form-grid">
            <label>کاربر XNET
              <select id="pg-local-user" required>
                <option value="">ابتدا فهرست را بارگذاری کنید</option>
              </select>
            </label>
            <label>حساب PasarGuard
              <select id="pg-external-user" required>
                <option value="">ابتدا اتصال را ذخیره کنید</option>
              </select>
            </label>
          </div>
          <div class="form-actions">
            <button class="btn" id="pg-map-save" type="button">ذخیره نگاشت انتخاب‌شده</button>
            <button class="btn" id="pg-sync" type="button">همگام‌سازی آمار</button>
          </div>
          <p class="error" id="pg-action-error"></p>
          <div id="pg-mappings" class="hint">هنوز فهرست نگاشت‌ها بارگذاری نشده است.</div>
          <div id="pg-users" class="hint"></div>
        </section>`;
    const pgStatus = $('#pg-status');
    const pgConfigError = $('#pg-config-error');
    const pgActionError = $('#pg-action-error');
    const pgLocalSelect = $('#pg-local-user');
    const pgExternalSelect = $('#pg-external-user');
    const pgMappings = $('#pg-mappings');
    const pgUsersSummary = $('#pg-users');
    const pgEsc = (v) => esc(String(v ?? ''));
    const pgBytes = (v) => {
      if (v === null || v === undefined) return 'نامشخص';
      const n = Number(v);
      if (!Number.isFinite(n)) return 'نامشخص';
      if (n === 0) return '۰ بایت';
      const units = ['B', 'KB', 'MB', 'GB', 'TB'];
      let x = n, i = 0;
      while (Math.abs(x) >= 1024 && i < units.length - 1) { x /= 1024; i++; }
      return `${x.toLocaleString('fa-IR', {maximumFractionDigits: 2})} ${units[i]}`;
    };
    const pgDate = (v) => {
      if (!v) return 'بدون تاریخ / نامشخص';
      const n = Number(v);
      const d = new Date(Number.isFinite(n) && n > 0 ? (n < 1e12 ? n * 1000 : n) : v);
      return Number.isNaN(d.getTime()) ? 'نامشخص' : d.toLocaleString('fa-IR');
    };
    let pgExternalUsers = [];

    async function pgLoad() {
      pgActionError.textContent = '';
      const status = await api('GET', '/api/admin/pasarguard/status');
      pgStatus.textContent = status.configured
        ? `اتصال تنظیم شده: ${status.base_url} | تعداد نگاشت‌ها: ${status.mapping_count} | آخرین همگام‌سازی: ${pgDate(status.last_sync_at)}${status.health && status.health.last_error ? ` | خطا: ${status.health.last_error} (${ago(status.health.last_checked_at)})` : ''}`
        : 'اتصال هنوز تنظیم نشده است.';
      const base = $('#pg-config-form [name="base_url"]');
      if (status.base_url && !base.value) base.value = status.base_url;

      const localResult = await api('GET', '/api/admin/users');
      const localUsers = localResult.users || [];
      pgLocalSelect.innerHTML = '<option value="">انتخاب کاربر XNET</option>' +
        localUsers.map(u => `<option value="${pgEsc(u.id)}">${pgEsc(u.username)} (ID: ${pgEsc(u.id)})</option>`).join('');

      const mapResult = await api('GET', '/api/admin/pasarguard/mappings');
      const mappings = mapResult.mappings || [];
      pgMappings.innerHTML = mappings.length
        ? `<div class="table-wrap"><table><thead><tr><th>کاربر XNET</th><th>شناسه PasarGuard</th><th>مصرف / حجم</th><th>انقضا</th><th>عملیات</th></tr></thead><tbody>${
            mappings.map(m => `<tr>
              <td>${pgEsc(m.username)} (ID: ${pgEsc(m.user_id)})</td>
              <td class="ltr">${pgEsc(m.pasarguard_user_id)}</td>
              <td>${m.used_traffic_bytes == null ? 'نامشخص' : pgBytes(m.used_traffic_bytes)} / ${m.data_limit_bytes == null ? 'نامشخص' : (Number(m.data_limit_bytes) === 0 ? 'نامحدود' : pgBytes(m.data_limit_bytes))}</td>
              <td>${pgEsc(pgDate(m.expire_at))}</td>
              <td><button class="btn" type="button" data-pg-unmap="${pgEsc(m.user_id)}">حذف نگاشت</button></td>
            </tr>`).join('')
          }</tbody></table></div>`
        : 'هیچ نگاشتی ثبت نشده است.';
      pgMappings.querySelectorAll('[data-pg-unmap]').forEach(btn => {
        btn.addEventListener('click', async () => {
          if (!confirm('نگاشت این کاربر حذف شود؟ این کار حساب PasarGuard یا اشتراک VPN را حذف نمی‌کند.')) return;
          try {
            await api('DELETE', `/api/admin/pasarguard/mappings/${encodeURIComponent(btn.dataset.pgUnmap)}`);
            toast('نگاشت حذف شد');
            await pgLoad();
          } catch (e) { pgActionError.textContent = e.message; }
        });
      });

      pgExternalSelect.innerHTML = '<option value="">انتخاب حساب PasarGuard</option>';
      pgExternalUsers = [];
      pgUsersSummary.textContent = '';
      if (status.configured) {
        const result = await api('GET', '/api/admin/pasarguard/users');
        pgExternalUsers = result.users || [];
        pgExternalSelect.innerHTML += pgExternalUsers.map(u => {
          const label = u.username || u.name || `حساب ${u.id}`;
          return `<option value="${pgEsc(u.id)}">${pgEsc(label)} (ID: ${pgEsc(u.id)}) — ${pgEsc(u.status ?? 'نامشخص')}</option>`;
        }).join('');
        pgUsersSummary.textContent = `حساب‌های قابل مشاهده در PasarGuard: ${pgExternalUsers.length}`;
      }
    }

    $('#pg-config-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      pgConfigError.textContent = '';
      const f = e.currentTarget;
      const button = f.querySelector('button[type="submit"]');
      button.disabled = true;
      try {
        const result = await api('PUT', '/api/admin/pasarguard/settings', {
          base_url: f.base_url.value.trim(),
          api_key: f.api_key.value
        });
        f.api_key.value = '';
        toast('اتصال بررسی و تنظیمات ذخیره شد');
        await pgLoad();
      } catch (err) {
        pgConfigError.textContent = err.message;
      } finally { button.disabled = false; }
    });

    $('#pg-refresh').addEventListener('click', async () => {
      try { await pgLoad(); toast('اطلاعات بروزرسانی شد'); }
      catch (e) { pgActionError.textContent = e.message; }
    });

    $('#pg-map-save').addEventListener('click', async () => {
      pgActionError.textContent = '';
      const localId = pgLocalSelect.value;
      const externalId = pgExternalSelect.value;
      if (!localId || !externalId) {
        pgActionError.textContent = 'یک کاربر از هر دو فهرست انتخاب کنید.';
        return;
      }
      const localName = pgLocalSelect.selectedOptions[0].textContent;
      const externalName = pgExternalSelect.selectedOptions[0].textContent;
      if (!confirm(`این نگاشت را تأیید می‌کنید؟\nXNET: ${localName}\nPasarGuard: ${externalName}\n\nنگاشت اشتباه باعث نمایش آمار حساب دیگری می‌شود.`)) return;
      try {
        await api('PUT', `/api/admin/pasarguard/mappings/${encodeURIComponent(localId)}`, {
          pasarguard_user_id: externalId
        });
        toast('نگاشت ذخیره شد');
        await pgLoad();
      } catch (e) { pgActionError.textContent = e.message; }
    });

    $('#pg-sync').addEventListener('click', async () => {
      pgActionError.textContent = '';
      const button = $('#pg-sync');
      button.disabled = true;
      try {
        const result = await api('POST', '/api/admin/pasarguard/sync', {});
        toast(`همگام‌سازی تمام شد؛ ${result.synced ?? 0} حساب بروزرسانی شد`);
        await pgLoad();
      } catch (e) { pgActionError.textContent = e.message; }
      finally { button.disabled = false; }
    });

    pgLoad().catch(e => {
      pgStatus.textContent = 'بارگذاری بخش PasarGuard ناموفق بود.';
      pgActionError.textContent = e.message;
    });
  };

  // ---- Guard: independent manual mapping and read-only usage
  pages.guard = async () => {
    $('#page').innerHTML = `${pageHead('Guard', 'مدیریت مستقل آمار و نگاشت دستی اشتراک‌ها')}
      <section class="card card-pad" id="guard-settings-form">
        <div class="section-head">
          <div>
            <h3 class="m0">اتصال Guard</h3>
            <div class="hint">فقط دریافت اطلاعات؛ بدون تغییر اشتراک یا اتصال VPN</div>
          </div>
          <button class="btn" id="guard-refresh" type="button">بروزرسانی</button>
        </div>
        <div id="guard-status" class="hint">در حال بررسی وضعیت...</div>
        <form id="guard-config-form">
          <label>آدرس پایه Guard
            <input name="base_url" class="ltr" type="url" placeholder="https://example.com" required>
          </label>
          <label>کلید API
            <input name="api_key" class="ltr" type="password" autocomplete="new-password"
              placeholder="برای حفظ کلید فعلی خالی بگذارید">
            <span class="hint">کلید ذخیره‌شده نمایش داده نمی‌شود.</span>
          </label>
          <p class="error" id="guard-config-error"></p>
          <div class="form-actions">
            <button class="btn primary" type="submit">بررسی اتصال و ذخیره</button>
          </div>
        </form>
        <div class="divider"></div>
        <h3>نگاشت دستی اشتراک‌ها</h3>
        <p class="hint">اتصال خودکار وجود ندارد؛ هر اشتراک Guard فقط به یک کاربر XNET متصل می‌شود.</p>
        <div class="form-grid">
          <label>کاربر XNET
            <select id="guard-local-user" required><option value="">در حال بارگذاری...</option></select>
          </label>
          <label>اشتراک Guard
            <select id="guard-external-user" required><option value="">ابتدا اتصال را تنظیم کنید</option></select>
          </label>
        </div>
        <div class="form-actions">
          <button class="btn" id="guard-map-save" type="button">ذخیره نگاشت</button>
          <button class="btn" id="guard-sync" type="button">همگام‌سازی آمار</button>
        </div>
        <p class="error" id="guard-action-error"></p>
        <div id="guard-mappings" class="hint">در حال بارگذاری نگاشت‌ها...</div>
        <div id="guard-users-summary" class="hint"></div>
      </section>`;

    const statusEl = $('#guard-status');
    const configError = $('#guard-config-error');
    const actionError = $('#guard-action-error');
    const localSelect = $('#guard-local-user');
    const externalSelect = $('#guard-external-user');
    const mappingsEl = $('#guard-mappings');
    const summaryEl = $('#guard-users-summary');
    const safe = (v) => esc(String(v ?? '—'));
    let externalUsers = [];

    async function loadGuard() {
      actionError.textContent = '';
      const status = await api('GET', '/api/admin/guard/status');
      statusEl.textContent = status.configured
        ? `اتصال تنظیم شده: ${status.base_url} | نگاشت‌ها: ${fa(status.mapping_count)} | آخرین همگام‌سازی: ${status.last_sync_at ? new Date(Number(status.last_sync_at) * 1000).toLocaleString('fa-IR') : 'هنوز انجام نشده'}${status.health && status.health.last_error ? ` | خطا: ${status.health.last_error} (${ago(status.health.last_checked_at)})` : ''}`
        : 'اتصال Guard هنوز تنظیم نشده است.';

      const base = $('#guard-config-form [name="base_url"]');
      if (status.base_url && !base.value) base.value = status.base_url;

      const localResult = await api('GET', '/api/admin/users');
      localSelect.innerHTML = '<option value="">انتخاب کاربر XNET</option>' +
        (localResult.users || []).map(u =>
          `<option value="${safe(u.id)}">${safe(u.username)} (ID: ${safe(u.id)})</option>`
        ).join('');

      const mapResult = await api('GET', '/api/admin/guard/mappings');
      const mappings = mapResult.mappings || [];
      mappingsEl.innerHTML = mappings.length
        ? `<div class="table-wrap"><table><thead><tr>
            <th>کاربر XNET</th><th>اشتراک Guard</th><th>وضعیت</th>
            <th>مصرف ۷ روز (خام)</th><th>مصرف کل (خام)</th><th>سقف (خام)</th><th>آخرین اتصال</th><th>عملیات</th>
          </tr></thead><tbody>${mappings.map(m => `<tr>
            <td>${safe(m.username)} (ID: ${safe(m.user_id)})</td>
            <td class="ltr">${safe(m.guard_username)} (${safe(m.guard_subscription_id)})</td>
            <td>${m.enabled == null ? 'بدون آمار' : (m.enabled ? 'فعال' : 'غیرفعال')} / ${m.activated == null ? '—' : (m.activated ? 'فعال‌سازی‌شده' : 'فعال‌نشده')}</td>
            <td>${safe(m.traffic_usage_raw)}</td>
            <td>${safe(m.total_usage_raw)}</td>
            <td>${safe(m.limit_usage_raw)}</td>
            <td>${safe(m.last_online_at)}</td>
            <td><button class="btn" type="button" data-guard-unmap="${safe(m.user_id)}">حذف نگاشت</button></td>
          </tr>`).join('')}</tbody></table></div>`
        : 'هیچ نگاشت دستی ثبت نشده است.';

      mappingsEl.querySelectorAll('[data-guard-unmap]').forEach(btn => {
        btn.addEventListener('click', async () => {
          if (!confirm('نگاشت Guard حذف شود؟ این کار اشتراک Guard یا VPN را حذف نمی‌کند.')) return;
          try {
            await api('DELETE', `/api/admin/guard/mappings/${encodeURIComponent(btn.dataset.guardUnmap)}`);
            toast('نگاشت Guard حذف شد');
            await loadGuard();
          } catch (e) { actionError.textContent = e.message; }
        });
      });

      externalSelect.innerHTML = '<option value="">انتخاب اشتراک Guard</option>';
      externalUsers = [];
      summaryEl.textContent = '';
      if (status.configured) {
        try {
          const result = await api('GET', '/api/admin/guard/users');
          externalUsers = result.users || [];
          externalSelect.innerHTML += externalUsers.map(u =>
            `<option value="${safe(u.id)}">${safe(u.username || 'بدون نام')} (ID: ${safe(u.id)})</option>`
          ).join('');
          summaryEl.textContent = `اشتراک‌های قابل مشاهده در Guard: ${fa(externalUsers.length)}`;
        } catch (e) {
          summaryEl.textContent = e.message;
        }
      }
    }

    $('#guard-config-form').addEventListener('submit', async (e) => {
      e.preventDefault();
      configError.textContent = '';
      const f = e.currentTarget;
      const button = f.querySelector('button[type="submit"]');
      button.disabled = true;
      try {
        await api('PUT', '/api/admin/guard/settings', {
          base_url: f.base_url.value.trim(),
          api_key: f.api_key.value
        });
        f.api_key.value = '';
        toast('اتصال Guard تأیید و ذخیره شد');
        await loadGuard();
      } catch (err) {
        configError.textContent = err.message;
      } finally {
        button.disabled = false;
      }
    });

    $('#guard-refresh').addEventListener('click', async () => {
      try {
        await loadGuard();
        toast('اطلاعات Guard بروزرسانی شد');
      } catch (e) { actionError.textContent = e.message; }
    });

    $('#guard-map-save').addEventListener('click', async () => {
      actionError.textContent = '';
      const localId = localSelect.value;
      const externalId = externalSelect.value;
      if (!localId || !externalId) {
        actionError.textContent = 'یک کاربر از هر دو فهرست انتخاب کنید.';
        return;
      }
      const localName = localSelect.selectedOptions[0].textContent;
      const externalName = externalSelect.selectedOptions[0].textContent;
      if (!confirm(`نگاشت زیر تأیید می‌شود؟\nXNET: ${localName}\nGuard: ${externalName}\n\nاطمینان حاصل کنید شناسه‌ها متعلق به یک حساب هستند.`)) return;
      try {
        await api('PUT', `/api/admin/guard/mappings/${encodeURIComponent(localId)}`, {
          guard_subscription_id: externalId
        });
        toast('نگاشت Guard ذخیره شد');
        await loadGuard();
      } catch (e) { actionError.textContent = e.message; }
    });

    $('#guard-sync').addEventListener('click', async () => {
      actionError.textContent = '';
      const button = $('#guard-sync');
      button.disabled = true;
      try {
        const result = await api('POST', '/api/admin/guard/sync', {});
        toast(`همگام‌سازی تمام شد؛ ${fa(result.synced || 0)} حساب بروزرسانی و ${fa(result.missing || 0)} اشتراک پیدا نشد`);
        await loadGuard();
      } catch (e) {
        actionError.textContent = e.message;
      } finally {
        button.disabled = false;
      }
    });

    loadGuard().catch(e => {
      statusEl.textContent = 'بارگذاری بخش Guard ناموفق بود.';
      actionError.textContent = e.message;
    });
  };

  // ---- Independent VPS monitoring
  pages.monitoring = async () => {
    const root = $('#page');
    root.innerHTML = `${pageHead('مانیتورینگ VPS', 'پایش مستقل سرورها و زیرساخت‌های XNET',
      `<button class="btn" id="mon-refresh">${ic('refresh')} بروزرسانی</button>
       <button class="btn primary" id="mon-add">${ic('plus')} افزودن VPS</button>`)}
      <div class="stats" id="mon-stats"></div>
      <section class="card card-pad">
        <div class="section-head">
          <div><h3 class="m0">سرورهای تحت مانیتورینگ</h3>
          <p>سرورهای VPN، وب‌سایت، بکاپ و سایر VPSها</p></div>
          <span class="hint" id="mon-updated">در حال دریافت اطلاعات...</span>
        </div>
        <div id="mon-list" class="monitor-grid">
          <div class="list-empty">در حال بارگذاری...</div>
        </div>
        <p class="error" id="mon-error"></p>
      </section>`;

    const listEl = $('#mon-list');
    const errorEl = $('#mon-error');
    let servers = [];

    const categories = {
      vpn: 'VPN', website: 'وب‌سایت', backup: 'بکاپ',
      test: 'تست', other: 'سایر'
    };
    const catName = (v) => categories[v] || 'سایر';
    const safe = (v) => esc(String(v ?? '—'));
    const percent = (v) => Math.max(0, Math.min(100, Number(v) || 0));
    const bar = (value, alert = 90) => {
      const n = percent(value);
      return `<div class="mon-bar ${n >= alert ? 'danger' : n >= alert * .8 ? 'warning' : ''}">
        <i data-pct="${n}"></i></div>`;
    };
    const status = (s) => s.status === 'online'
      ? badge('آنلاین', 'ok')
      : s.status === 'disabled' ? badge('غیرفعال', '') : badge('آفلاین', 'bad');
    const metric = (s, key) => Number(s.metrics?.[key] || 0);
    const memory = (s) => s.metrics?.memory || {};
    const disk = (s) => {
      const disks = s.metrics?.disks || [];
      return disks.length ? Math.max(...disks.map(d => Number(d.percent) || 0)) : null;
    };
    const progress = (value, threshold) => value == null
      ? '<span class="hint">—</span>'
      : `<div class="mon-progress"><div class="mon-progress-top"><span>${fa(value)}٪</span>${bar(value, threshold)}</div></div>`;

    function render() {
      const online = servers.filter(s => s.status === 'online').length;
      const offline = servers.filter(s => s.status === 'offline').length;
      const disabled = servers.filter(s => s.status === 'disabled').length;
      const avgCpu = servers.filter(s => s.status === 'online' && s.metrics)
        .map(s => metric(s, 'cpu_percent'));
      const cpu = avgCpu.length ? avgCpu.reduce((a,b) => a+b, 0) / avgCpu.length : null;

      $('#mon-stats').innerHTML = `
        <div class="card stat"><div class="stat-top"><span class="l">کل VPSها</span><span class="stat-ic">${ic('server')}</span></div><div class="n">${fa(servers.length)}</div><div class="s">ثبت‌شده در مانیتورینگ</div></div>
        <div class="card stat"><div class="stat-top"><span class="l">آنلاین</span><span class="stat-ic ok">${ic('activity')}</span></div><div class="n">${fa(online)}</div><div class="s">در حال ارسال اطلاعات</div></div>
        <div class="card stat"><div class="stat-top"><span class="l">آفلاین</span><span class="stat-ic warn">${ic('info')}</span></div><div class="n">${fa(offline)}</div><div class="s">${fa(disabled)} سرور غیرفعال</div></div>
        <div class="card stat"><div class="stat-top"><span class="l">میانگین CPU</span><span class="stat-ic info">${ic('activity')}</span></div><div class="n">${cpu == null ? '—' : `${cpu.toFixed(1)}٪`}</div><div class="s">فقط VPSهای آنلاین</div></div>`;

      if (!servers.length) {
        listEl.innerHTML = `<div class="list-empty">
          <div class="act-ic mon-empty-icon">${ic('server')}</div>
          هنوز VPS مانیتورینگی ثبت نشده است.<br>
          <span class="hint">برای شروع، روی «افزودن VPS» بزنید.</span>
        </div>`;
        return;
      }

      listEl.innerHTML = servers.map(s => {
        const m = s.metrics;
        const mem = memory(s);
        const diskValue = disk(s);
        return `<article class="mon-card">
          <div class="mon-card-head">
            <div class="mon-card-title">
              <span class="act-ic">${ic('server')}</span>
              <div><strong>${safe(s.name)}</strong><small>${safe(s.host)} · ${catName(s.category)}</small></div>
            </div>
            ${status(s)}
          </div>
          <div class="mon-card-desc">${safe(s.description || 'بدون توضیحات')}</div>
          <div class="mon-metrics">
            <div><div class="mon-label">CPU</div><strong>${m ? `${Number(m.cpu_percent || 0).toFixed(1)}٪` : '—'}</strong>${progress(m ? m.cpu_percent : null, s.cpu_alert)}</div>
            <div><div class="mon-label">RAM</div><strong>${m?.memory ? `${Number(mem.percent || 0).toFixed(1)}٪` : '—'}</strong>${progress(m?.memory ? mem.percent : null, s.ram_alert)}</div>
            <div><div class="mon-label">دیسک</div><strong>${diskValue == null ? '—' : `${diskValue.toFixed(1)}٪`}</strong>${progress(diskValue, s.disk_alert)}</div>
            <div><div class="mon-label">دریافت شبکه</div><strong>${m?.network ? fmtSpeed(m.network.rx_bps) : '—'}</strong></div>
            <div><div class="mon-label">ارسال شبکه</div><strong>${m?.network ? fmtSpeed(m.network.tx_bps) : '—'}</strong></div>
          </div>
          <div class="mon-card-foot">
            <span class="hint">آخرین ارتباط: ${s.last_seen_at ? ago(s.last_seen_at) : 'هرگز'}</span>
            <div class="btn-group">
              <button class="btn sm" data-mon-detail="${s.id}">جزئیات و نمودار</button>
              <button class="btn sm" data-mon-edit="${s.id}">ویرایش</button>
              <button class="btn sm danger" data-mon-delete="${s.id}">حذف</button>
            </div>
          </div>
        </article>`;
      }).join('');
      paint(root);
    }

    async function load() {
      errorEl.textContent = '';
      const result = await api('GET', '/api/admin/monitoring/servers');
      servers = result.servers || [];
      render();
      refreshSysStatus();
      $('#mon-updated').textContent = `آخرین بروزرسانی: ${new Date().toLocaleTimeString('fa-IR')}`;
    }
    pages.monitoringRefresh = load;

    function serverForm(s = {}) {
      const edit = !!s.id;
      openModal(edit ? 'ویرایش VPS' : 'افزودن VPS جدید', `
        <form class="form-grid mon-form">
          <div class="form-section mon-form-section">
            <h3>${edit ? 'اطلاعات سرور' : 'مشخصات سرور جدید'}</h3>
            <label>نام نمایشی<input name="name" required maxlength="80" value="${safe(s.name || '')}" placeholder="مثلاً VPS آلمان"></label>
            <label>IP یا دامنه<input name="host" required maxlength="255" class="ltr" value="${safe(s.host || '')}" placeholder="203.0.113.10"></label>
            <label>نوع سرور<select name="category">
              ${Object.entries(categories).map(([k,v]) => `<option value="${k}" ${s.category === k ? 'selected' : ''}>${v}</option>`).join('')}
            </select></label>
            <label class="mon-full">توضیحات<textarea name="description" rows="2" maxlength="500">${safe(s.description || '')}</textarea></label>
          </div>
          <div class="form-section mon-form-section">
            <h3>آستانه هشدار</h3>
            <div class="grid-2 even mon-threshold-grid">
              <label>CPU (درصد)<input name="cpu_alert" type="number" min="1" max="100" value="${s.cpu_alert ?? 90}" required></label>
              <label>RAM (درصد)<input name="ram_alert" type="number" min="1" max="100" value="${s.ram_alert ?? 90}" required></label>
              <label>دیسک (درصد)<input name="disk_alert" type="number" min="1" max="100" value="${s.disk_alert ?? 90}" required></label>
              <label>مهلت آفلاین (ثانیه)<input name="offline_after_seconds" type="number" min="30" max="3600" value="${s.offline_after_seconds ?? 90}" required></label>
            </div>
            ${edit ? `<label class="check-row"><input type="checkbox" name="enabled" ${s.enabled ? 'checked' : ''}> مانیتورینگ فعال باشد</label>` : ''}
          </div>
          <p class="error"></p>
          <div class="form-actions"><button class="btn primary" type="submit">${edit ? 'ذخیره تغییرات' : 'ساخت VPS و دریافت دستور نصب'}</button></div>
        </form>`, async (f) => {
          const data = {
            name: f.elements.name.value.trim(),
            host: f.elements.host.value.trim(),
            category: f.elements.category.value,
            description: f.elements.description.value.trim(),
            cpu_alert: Number(f.elements.cpu_alert.value),
            ram_alert: Number(f.elements.ram_alert.value),
            disk_alert: Number(f.elements.disk_alert.value),
            offline_after_seconds: Number(f.elements.offline_after_seconds.value)
          };
          if (edit) {
            data.enabled = f.elements.enabled.checked;
            await api('PUT', `/api/admin/monitoring/servers/${s.id}`, data);
            closeModal();
            toast('تنظیمات VPS ذخیره شد');
            await load();
          } else {
            const result = await api('POST', '/api/admin/monitoring/servers', data);
            closeModal();
            showInstall(result);
            await load();
          }
        }, { wide: true });
    }

    function showInstall(result) {
      const config = JSON.stringify({
        server_id: result.id,
        token: result.token,
        base_url: 'https://core.xnetify.ir'
      });
      const encoded = btoa(unescape(encodeURIComponent(config)));
      const command = `set -e
if ! command -v python3 >/dev/null 2>&1 || ! command -v curl >/dev/null 2>&1; then
  if command -v apt-get >/dev/null 2>&1; then
    apt-get update
    apt-get install -y python3 curl
  elif command -v dnf >/dev/null 2>&1; then
    dnf install -y python3 curl
  elif command -v yum >/dev/null 2>&1; then
    yum install -y python3 curl
  elif command -v apk >/dev/null 2>&1; then
    apk add --no-cache python3 curl
  elif command -v zypper >/dev/null 2>&1; then
    zypper --non-interactive install python3 curl
  elif command -v pacman >/dev/null 2>&1; then
    pacman -Sy --noconfirm python curl
  else
    echo "Python 3 and curl are required. Install them manually."
    exit 1
  fi
fi
PYTHON_BIN="$(command -v python3)"
install -d -m 700 /etc/xnet-monitor
curl -fsSL https://core.xnetify.ir/xnet-monitor-agent.py -o /usr/local/bin/xnet-monitor-agent.py
chmod 755 /usr/local/bin/xnet-monitor-agent.py
echo '${encoded}' | base64 -d > /etc/xnet-monitor/config.json
chmod 600 /etc/xnet-monitor/config.json
cat > /etc/systemd/system/xnet-monitor.service <<'UNIT'
[Unit]
Description=XNET VPS Monitoring Agent
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
ExecStart=/usr/bin/env python3 /usr/local/bin/xnet-monitor-agent.py
Restart=always
RestartSec=5
User=root

[Install]
WantedBy=multi-user.target
UNIT
systemctl daemon-reload
systemctl enable --now xnet-monitor
systemctl status xnet-monitor --no-pager`;
      openModal('نصب Agent مانیتورینگ', `
        <div class="callout"><strong>VPS با شناسه ${fa(result.id)} ساخته شد.</strong><br>
          این توکن فقط یک‌بار نمایش داده می‌شود. دستور زیر را روی همان VPS و با دسترسی root اجرا کنید.</div>
        <label>دستور نصب کامل<textarea id="mon-install-command" class="ltr mono" rows="17" readonly></textarea></label>
        <div class="form-actions"><button class="btn primary" type="button" id="mon-copy-install">کپی دستور نصب</button></div>
        <p class="hint">Agent هر ۱۵ ثانیه اطلاعات را از طریق HTTPS ارسال می‌کند. هیچ پورت ورودی روی VPS باز نمی‌شود.</p>
      `, null, { wide: true, noFocus: true });
      $('#mon-install-command').value = command;
      $('#mon-copy-install').addEventListener('click', () => copyText(command));
    }

    async function showDetail(id, range = '24h') {
      const [detail, history] = await Promise.all([
        api('GET', `/api/admin/monitoring/servers/${id}`),
        api('GET', `/api/admin/monitoring/servers/${id}/history?range=${range}`)
      ]);
      const s = detail.server;
      const points = history.metrics || [];
      const series = [
        { key: 'cpu_percent', label: 'CPU', color: '#8b8bff' },
        { key: 'memory', label: 'RAM', color: '#39cba0' },
        { key: 'disk', label: 'دیسک', color: '#f2b65e' }
      ];
      function values(item) {
        if (item.key === 'memory') return points.map(p => Number(p.metrics?.memory?.percent || 0));
        if (item.key === 'disk') return points.map(p => Math.max(0, ...(p.metrics?.disks || []).map(d => Number(d.percent) || 0)));
        return points.map(p => Number(p.metrics?.[item.key] || 0));
      }
      function chart(item) {
        const vals = values(item);
        if (vals.length < 2) return `<div class="mon-chart-empty">برای رسم نمودار، حداقل دو نمونه اطلاعات لازم است.</div>`;
        const coords = vals.map((v,i) => `${(i/(vals.length-1))*700},${190-(percent(v)/100)*170}`).join(' ');
        return `<div class="mon-chart"><div class="mon-chart-label">${item.label}</div>
          <svg viewBox="0 0 700 205" role="img" aria-label="نمودار ${item.label}">
            <path d="M0 20H700 M0 105H700 M0 190H700" stroke="currentColor" opacity=".12" fill="none"/>
            <polyline points="${coords}" fill="none" stroke="${item.color}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
          </svg>
          <div class="mon-chart-foot"><span>کمینه: ${Math.min(...vals).toFixed(1)}٪</span><span>میانگین: ${(vals.reduce((a,b)=>a+b,0)/vals.length).toFixed(1)}٪</span><span>بیشینه: ${Math.max(...vals).toFixed(1)}٪</span></div>
        </div>`;
      }
      const m = s.metrics || {};
      openModal(`جزئیات ${s.name}`, `
        <div class="mon-detail-head">${status(s)} <span class="hint">${safe(s.host)} · ${catName(s.category)}</span></div>
        <div class="stats mon-detail-stats">
          <div class="card stat"><div class="l">CPU</div><div class="n">${m.cpu_percent == null ? '—' : `${Number(m.cpu_percent).toFixed(1)}٪`}</div></div>
          <div class="card stat"><div class="l">RAM</div><div class="n">${m.memory ? `${Number(m.memory.percent).toFixed(1)}٪` : '—'}</div><div class="s">${m.memory ? `${fmtBytes(m.memory.used_bytes)} از ${fmtBytes(m.memory.total_bytes)}` : ''}</div></div>
          <div class="card stat"><div class="l">Swap</div><div class="n">${m.swap ? `${Number(m.swap.percent).toFixed(1)}٪` : '—'}</div></div>
          <div class="card stat"><div class="l">Uptime</div><div class="n">${m.uptime_seconds == null ? '—' : `${fa(Math.floor(m.uptime_seconds/86400))} روز`}</div></div>
        </div>
        <div class="section-head"><h3>تاریخچه مصرف منابع</h3>
          <div class="chips">${[['1h','۱ ساعت'],['24h','۲۴ ساعت'],['7d','۷ روز']].map(([v,t])=>`<button class="chip ${range===v?'active':''}" data-mon-range="${v}">${t}</button>`).join('')}</div>
        </div>
        ${series.map(chart).join('')}
        <div class="card card-pad">
          <h3>اطلاعات تکمیلی</h3>
          <p>بار سیستم: ${safe((m.load || []).join(' · ') || '—')}</p>
          <p>دریافت شبکه: ${m.network ? fmtSpeed(m.network.rx_bps) : '—'} | ارسال: ${m.network ? fmtSpeed(m.network.tx_bps) : '—'}</p>
          <p>ترافیک دریافتی: ${m.network ? fmtBytes(m.network.rx_bytes) : '—'} | ارسالی: ${m.network ? fmtBytes(m.network.tx_bytes) : '—'}</p>
          <p>آخرین ارتباط: ${s.last_seen_at ? fmtDate(s.last_seen_at) : 'هرگز'}</p>
          <p>IP اتصال Agent: <bdi>${safe(s.last_ip || '—')}</bdi></p>
          <h4>فضای دیسک</h4>
          ${(m.disks || []).map(d => `<p>${safe(d.mount)}: ${fmtBytes(d.used_bytes)} از ${fmtBytes(d.total_bytes)} (${Number(d.percent).toFixed(1)}٪)</p>`).join('') || '<span class="hint">اطلاعاتی موجود نیست</span>'}
          <p>دما: ${(m.temperatures || []).length ? m.temperatures.map(t=>`${Number(t).toFixed(1)}°C`).join(' · ') : 'در دسترس نیست'}</p>
        </div>
      `, null, { wide: true, noFocus: true });
      $$('[data-mon-range]').forEach(b => b.addEventListener('click', () => {
        showDetail(id, b.dataset.monRange).catch(e => toast(e.message, true));
      }));
    }

    $('#mon-add').addEventListener('click', () => serverForm());
    $('#mon-refresh').addEventListener('click', () => load().then(() => toast('اطلاعات بروزرسانی شد')).catch(e => toast(e.message, true)));
    listEl.addEventListener('click', async (e) => {
      const detail = e.target.closest('[data-mon-detail]');
      const edit = e.target.closest('[data-mon-edit]');
      const del = e.target.closest('[data-mon-delete]');
      try {
        if (detail) await showDetail(Number(detail.dataset.monDetail));
        if (edit) {
          const s = servers.find(x => x.id === Number(edit.dataset.monEdit));
          if (s) serverForm(s);
        }
        if (del) {
          const id = Number(del.dataset.monDelete);
          const s = servers.find(x => x.id === id);
          if (!s || !confirm(`VPS «${s.name}» و تمام تاریخچه آن حذف شود؟`)) return;
          await api('DELETE', `/api/admin/monitoring/servers/${id}`);
          toast('VPS و تاریخچه آن حذف شد');
          await load();
        }
      } catch (e) { toast(e.message, true); }
    });

    try { await load(); }
    catch (e) { errorEl.textContent = e.message; listEl.innerHTML = '<div class="list-empty">دریافت اطلاعات ناموفق بود.</div>'; }
  };

  // Live refresh of usage (dashboard + users) while nothing is being edited.
  setInterval(() => {
    if (document.hidden || !$('#modal').classList.contains('hidden') || $('#app-view').classList.contains('hidden')) return;
    if (current === 'users' || current === 'dashboard') { const q = $('#user-q')?.value; guard(async () => { await pages[current](); paint($('#page')); })().then(() => { if (q && $('#user-q')) { $('#user-q').value = q; $('#user-q').dispatchEvent(new Event('input')); } }); }
  }, 30000);

  // Refresh monitoring independently without reloading other pages.
  setInterval(() => {
    if (current !== 'monitoring' || document.hidden ||
        !$('#modal').classList.contains('hidden') ||
        $('#app-view').classList.contains('hidden')) return;
    guard(async () => {
      if (typeof pages.monitoringRefresh === 'function') await pages.monitoringRefresh();
    })();
  }, 3000);

  // --------------------------------------------------------------- boot
  window.addEventListener('hashchange', () => { const p = location.hash.slice(1); if (p !== current && pages[p]) go(p); });
  api('GET', '/api/admin/me').then((r) => showApp(r.username)).catch(() => showLogin());
})();
