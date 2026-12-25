/* CueFrame — local TikTok scheduling studio.
   Vanilla JS, no build step, no external dependencies. */
(() => {
  'use strict';

  // ───────────────────────────── Constants ─────────────────────────────

  const SESSION = document.body.dataset.sessionKey || '';

  const MAX_BYTES = 1024 ** 3;
  const ALLOWED_EXTENSIONS = ['.mp4', '.mov', '.m4v', '.webm', '.avi'];
  const CAPTION_LIMIT = 4000;
  const PRIVACY_VALUES = ['everyone', 'friends', 'private'];

  const EDITABLE = new Set(['draft', 'failed', 'missed']);
  const ACTIVE = new Set(['scheduled', 'publishing']);

  const STATE_META = {
    draft: { label: 'Draft', tone: 'neutral' },
    scheduled: { label: 'Scheduled', tone: 'accent' },
    publishing: { label: 'Publishing', tone: 'info', working: true },
    published: { label: 'Posted', tone: 'success' },
    failed: { label: 'Failed', tone: 'danger' },
    missed: { label: 'Missed', tone: 'warn' },
    review: { label: 'Needs review', tone: 'warn' },
  };

  const FILTERS = [
    { id: 'all', test: () => true },
    { id: 'drafts', test: (post) => ['draft', 'failed', 'missed'].includes(post.state) },
    { id: 'scheduled', test: (post) => ACTIVE.has(post.state) },
    { id: 'review', test: (post) => post.state === 'review' },
    { id: 'published', test: (post) => post.state === 'published' },
  ];

  const PENDING_LABEL = { cancel: 'Cancelling…', remove: 'Removing…', reopen: 'Returning…', 'mark-posted': 'Marking…' };

  const EMPTY_COPY = {
    all: { icon: 'inbox', title: 'Your pipeline is empty', text: 'Upload a TikTok in the composer, pick its moment, and CueFrame will post it through Chrome.' },
    drafts: { icon: 'edit', title: 'No drafts waiting', text: 'Videos you save for later will sit here until you schedule them.' },
    scheduled: { icon: 'clock', title: 'Nothing in motion', text: 'Posts waiting for their moment will appear here. Keep CueFrame open when the time comes.' },
    review: { icon: 'alert', title: 'Nothing needs a look', text: 'If CueFrame cannot confirm a TikTok post, it waits here for you to check.' },
    published: { icon: 'check', title: 'Nothing posted yet', text: 'Posts CueFrame has published to TikTok will be listed here.' },
  };

  const ICONS = {
    calendar: '<svg viewBox="0 0 24 24" width="13" height="13" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="5" width="18" height="16" rx="2"/><path d="M16 3v4M8 3v4M3 11h18"/></svg>',
    edit: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 20h4L18.5 9.5a2.1 2.1 0 0 0-3-3L5 17v3Z"/><path d="m13.5 7.5 3 3"/></svg>',
    trash: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 7h16"/><path d="M9 7V4h6v3"/><path d="m6 7 1 13h10l1-13"/><path d="M10 11v5M14 11v5"/></svg>',
    undo: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 14 4 9l5-5"/><path d="M4 9h10a6 6 0 0 1 0 12h-3"/></svg>',
    alert: '<svg viewBox="0 0 24 24" width="14" height="14" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 7.5v5"/><circle cx="12" cy="16.3" r=".7" fill="currentColor" stroke="none"/></svg>',
    external: '<svg viewBox="0 0 24 24" width="12" height="12" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M14 4h6v6"/><path d="M20 4 10 14"/><path d="M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/></svg>',
    video: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="6" width="13" height="12" rx="2"/><path d="m16 10 5-3v10l-5-3"/></svg>',
    inbox: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 13h4l2 3h4l2-3h4"/><path d="M5.5 5h13l2.5 8v5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-5l2.5-8Z"/></svg>',
    clock: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></svg>',
    check: '<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m5 12.5 4.5 4.5L19 7.5"/></svg>',
    tiktok: '<svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true"><path fill="currentColor" d="M16.6 3c.3 2.1 1.5 3.6 3.9 3.8v3c-1.5.1-2.9-.3-4.3-1.2v5.1c0 4.5-3.7 7.9-8 6.9-2.4-.6-4-2.8-4.1-5.4-.1-3.2 2.4-5.8 5.4-6.1.4 0 .9 0 1.3.1v3.3c-.4-.1-.8-.2-1.2-.2-1.5 0-2.7 1.2-2.7 2.8 0 1.5 1.2 2.7 2.7 2.7s2.7-1.2 2.7-2.7V3h4.3Z"/></svg>',
  };

  // ───────────────────────────── DOM references ─────────────────────────────

  const $ = (selector, root = document) => root.querySelector(selector);
  const $$ = (selector, root = document) => Array.from(root.querySelectorAll(selector));

  const refs = {
    howBtn: $('#how-btn'), tiktokBtn: $('#tiktok-btn'), tiktokDot: $('#tiktok-dot'), tiktokLabel: $('#tiktok-label'),
    appBanner: $('#app-banner'), appBannerText: $('#app-banner-text'), appBannerBtn: $('#app-banner-btn'),

    composer: $('#composer'), composerTitle: $('#composer-title'), newPostBtn: $('#new-post-btn'),
    composerForm: $('#composer-form'), composerFields: $('#composer-fields'),
    dropzone: $('#dropzone'), videoInput: $('#video-input'), mediaCard: $('#media-card'), videoPreview: $('#video-preview'),
    mediaName: $('#media-name'), mediaSize: $('#media-size'), mediaDuration: $('#media-duration'), replaceVideoBtn: $('#replace-video-btn'),
    accountStripHandle: $('#account-strip-handle'), accountStripStatus: $('#account-strip-status'), accountStripBtn: $('#account-strip-btn'),
    caption: $('#caption'), captionCount: $('#caption-count'), captionHint: $('#caption-hint'), privacy: $('#privacy'),
    due: $('#due'), tzLabel: $('#tz-label'), presetButtons: $$('[data-preset]'), dueHint: $('#due-hint'),

    composerError: $('#composer-error'), composerErrorText: $('#composer-error-text'),
    composerProgress: $('#composer-progress'), composerProgressLabel: $('#composer-progress-label'),
    composerProgressPct: $('#composer-progress-pct'), composerProgressBar: $('#composer-progress-bar'),
    saveBtn: $('#save-btn'), saveBtnLabel: $('#save-btn-label'), scheduleBtn: $('#schedule-btn'), scheduleBtnLabel: $('#schedule-btn-label'),

    liveChip: $('#live-chip'), liveLabel: $('#live-label'), tabs: $$('.tab[data-filter]'), queueList: $('#queue-list'),

    tiktokDialog: $('#tiktok-dialog'), tiktokDialogHandle: $('#tiktok-dialog-handle'),
    tiktokDialogStatus: $('#tiktok-dialog-status'), tiktokDialogMessage: $('#tiktok-dialog-message'),
    tiktokLoginBtn: $('#tiktok-login-btn'), tiktokCheckBtn: $('#tiktok-check-btn'), tiktokResetBtn: $('#tiktok-reset-btn'),
    profileLink: $('#profile-link'),

    confirmDialog: $('#confirm-dialog'), confirmTitle: $('#confirm-title'), confirmMessage: $('#confirm-message'),
    confirmCancelBtn: $('#confirm-cancel-btn'), confirmOkBtn: $('#confirm-ok-btn'),

    howDialog: $('#how-dialog'), toasts: $('#toasts'),
  };

  // ───────────────────────────── State ─────────────────────────────

  const state = {
    tiktok: { status: 'unknown', account: null, message: '', checked_at: null, busy: false },
    posts: [],
    loaded: false,
    offline: false,
    stale: false,
    filter: 'all',
    busy: new Set(),
    snapshotKey: '',
    composer: null,
  };

  let confirmResolver = null;
  let snapshotInFlight = false;
  let snapshotQueued = false;

  // ───────────────────────────── Small helpers ─────────────────────────────

  class ApiError extends Error {
    constructor(message, status = 0) {
      super(message);
      this.name = 'ApiError';
      this.status = status;
    }
  }

  function mk(tag, attrs, ...children) {
    const node = document.createElement(tag);
    if (attrs) {
      for (const [name, value] of Object.entries(attrs)) {
        if (value === null || value === undefined || value === false) continue;
        if (name === 'class') node.className = value;
        else if (name === 'text') node.textContent = value;
        else if (name === 'dataset') Object.assign(node.dataset, value);
        else node.setAttribute(name, value === true ? '' : String(value));
      }
    }
    for (const child of children.flat(Infinity)) {
      if (child === null || child === undefined || child === false) continue;
      node.append(child instanceof Node ? child : document.createTextNode(String(child)));
    }
    return node;
  }

  function icon(name) {
    const template = document.createElement('template');
    template.innerHTML = ICONS[name] || '';
    return template.content.firstElementChild || document.createTextNode('');
  }

  function formatCount(value) {
    return Number(value).toLocaleString('en-US');
  }

  function formatDateTime(seconds) {
    const date = new Date(seconds * 1000);
    const options = { weekday: 'short', month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' };
    if (date.getFullYear() !== new Date().getFullYear()) options.year = 'numeric';
    try { return date.toLocaleString(undefined, options); } catch (error) { return date.toLocaleString(); }
  }

  function relativeTime(seconds) {
    const delta = seconds * 1000 - Date.now();
    const future = delta >= 0;
    const abs = Math.abs(delta);
    if (abs < 60000) return future ? 'in under a minute' : 'just now';
    if (abs < 3600000) {
      const minutes = Math.floor(abs / 60000);
      return future ? `in ${minutes} min` : `${minutes} min ago`;
    }
    if (abs < 86400000) {
      const hours = Math.floor(abs / 3600000);
      const minutes = Math.floor((abs % 3600000) / 60000);
      const span = minutes ? `${hours}h ${minutes}m` : `${hours}h`;
      return future ? `in ${span}` : `${span} ago`;
    }
    const days = Math.max(1, Math.round(abs / 86400000));
    return future ? `in ${days} day${days === 1 ? '' : 's'}` : `${days} day${days === 1 ? '' : 's'} ago`;
  }

  function relativeForDue(seconds) {
    return seconds * 1000 <= Date.now() ? 'due now' : relativeTime(seconds);
  }

  function formatDuration(seconds) {
    const total = Math.max(0, Math.round(Number(seconds) || 0));
    if (!total) return '';
    const hours = Math.floor(total / 3600);
    const minutes = Math.floor((total % 3600) / 60);
    const secs = total % 60;
    return hours
      ? `${hours}:${String(minutes).padStart(2, '0')}:${String(secs).padStart(2, '0')}`
      : `${minutes}:${String(secs).padStart(2, '0')}`;
  }

  function formatBytes(bytes) {
    const value = Number(bytes) || 0;
    if (value < 1024) return `${value} B`;
    if (value < 1048576) return `${(value / 1024).toFixed(value < 10240 ? 1 : 0)} KB`;
    if (value < 1073741824) return `${(value / 1048576).toFixed(value < 104857600 ? 1 : 0)} MB`;
    return `${(value / 1073741824).toFixed(2)} GB`;
  }

  function clamp(value, min, max) {
    return Math.min(max, Math.max(min, value));
  }

  function prefersReducedMotion() {
    try { return window.matchMedia('(prefers-reduced-motion: reduce)').matches; } catch (error) { return false; }
  }

  function toLocalInput(date) {
    const pad = (n) => String(n).padStart(2, '0');
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
  }

  function inputToTimestamp(value) {
    if (!value) return null;
    const parsed = new Date(value);
    const time = parsed.getTime();
    return Number.isFinite(time) ? Math.floor(time / 1000) : NaN;
  }

  function defaultDueValue() {
    const date = new Date(Date.now() + 15 * 60000);
    date.setSeconds(0, 0);
    date.setMinutes(Math.ceil(date.getMinutes() / 15) * 15);
    return toLocalInput(date);
  }

  function presetDate(kind) {
    const now = new Date();
    if (kind === '1h' || kind === '3h') {
      const date = new Date(now.getTime() + (kind === '1h' ? 60 : 180) * 60000);
      date.setSeconds(0, 0);
      date.setMinutes(Math.ceil(date.getMinutes() / 5) * 5);
      return date;
    }
    if (kind === 'tomorrow9') return new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1, 9, 0, 0, 0);
    if (kind === 'tomorrow19') return new Date(now.getFullYear(), now.getMonth(), now.getDate() + 1, 19, 0, 0, 0);
    return null;
  }

  function timezoneLabel() {
    try {
      const parts = new Intl.DateTimeFormat(undefined, { timeZoneName: 'short' }).formatToParts(new Date());
      const part = parts.find((item) => item.type === 'timeZoneName');
      if (part) return part.value;
      return Intl.DateTimeFormat().resolvedOptions().timeZone || '';
    } catch (error) { return ''; }
  }

  // ───────────────────────────── API ─────────────────────────────

  async function api(path, options = {}) {
    const { method = 'GET', json } = options;
    const headers = { 'X-CueFrame': SESSION };
    const init = { method, headers, credentials: 'same-origin' };
    if (json !== undefined) {
      headers['Content-Type'] = 'application/json';
      init.body = JSON.stringify(json);
    }
    let response;
    try {
      response = await fetch(path, init);
    } catch (error) {
      throw new ApiError('CueFrame is not responding. Is the app still running on this PC?', 0);
    }
    if (response.status === 204) return null;
    let data = null;
    try { data = await response.json(); } catch (error) { data = null; }
    if (!response.ok) {
      const message = data && typeof data.error === 'string' ? data.error : `Request failed (HTTP ${response.status}).`;
      if (response.status === 403) sessionLost();
      throw new ApiError(message, response.status);
    }
    return data;
  }

  function uploadPost(identifier, formData, onProgress) {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open('POST', `/api/posts/${encodeURIComponent(identifier)}`);
      xhr.setRequestHeader('X-CueFrame', SESSION);
      xhr.responseType = 'text';
      if (onProgress) {
        xhr.upload.addEventListener('progress', (event) => {
          if (event.lengthComputable && event.total > 0) onProgress('uploading', Math.round((event.loaded / event.total) * 100));
        });
        xhr.upload.addEventListener('load', () => onProgress('processing', 100));
      }
      xhr.addEventListener('load', () => {
        let data = null;
        try { data = xhr.responseText ? JSON.parse(xhr.responseText) : null; } catch (error) { data = null; }
        if (xhr.status >= 200 && xhr.status < 300) { resolve(data); return; }
        const message = data && typeof data.error === 'string' ? data.error : `Request failed (HTTP ${xhr.status}).`;
        if (xhr.status === 403) sessionLost();
        reject(new ApiError(message, xhr.status));
      });
      xhr.addEventListener('error', () => reject(new ApiError('CueFrame is not responding. Is the app still running on this PC?', 0)));
      xhr.addEventListener('abort', () => reject(new ApiError('The upload was cancelled.', 0)));
      xhr.send(formData);
    });
  }

  // ───────────────────────────── Toasts & banners ─────────────────────────────

  function toast(message, tone = 'info', timeout) {
    if (!message) return;
    const node = mk('div', { class: `toast ${tone === 'info' ? '' : tone}`.trim() });
    const text = mk('div', { class: 'toast-text', text: String(message) });
    const close = mk('button', { type: 'button', class: 'toast-close', 'aria-label': 'Dismiss notification' }, '×');
    let timer = null;
    const dismiss = () => {
      if (!node.isConnected) return;
      if (timer) clearTimeout(timer);
      node.classList.add('is-leaving');
      setTimeout(() => node.remove(), 220);
    };
    close.addEventListener('click', dismiss);
    node.append(text, close);
    refs.toasts.append(node);
    while (refs.toasts.children.length > 5) refs.toasts.firstElementChild.remove();
    timer = setTimeout(dismiss, timeout || (tone === 'error' ? 9000 : 5500));
  }

  function sessionLost() {
    if (state.stale) return;
    state.stale = true;
    state.offline = false;
    updateBanner();
    updateLiveChip();
  }

  function updateBanner() {
    if (state.stale) {
      refs.appBanner.hidden = false;
      refs.appBannerText.textContent = 'CueFrame restarted. Reload this tab to reconnect.';
      refs.appBannerBtn.textContent = 'Reload';
    } else if (state.offline) {
      refs.appBanner.hidden = false;
      refs.appBannerText.textContent = 'CueFrame is not responding. Is the app window still open?';
      refs.appBannerBtn.textContent = 'Try again';
    } else {
      refs.appBanner.hidden = true;
    }
  }

  function updateLiveChip() {
    const chip = refs.liveChip;
    chip.classList.toggle('is-stale', state.stale);
    chip.classList.toggle('is-off', !state.stale && state.offline);
    refs.liveLabel.textContent = state.stale
      ? 'Reload needed'
      : state.offline ? 'Reconnecting…' : state.loaded ? 'Live' : 'Connecting…';
  }

  // ───────────────────────────── TikTok status UI ─────────────────────────────

  function renderTikTokUI() {
    const session = state.tiktok || {};
    const status = session.status || 'unknown';
    const account = session.account || '';
    const busy = !!session.busy;

    let label = 'TikTok · checking…';
    let dot = '';
    let strip = 'Checking TikTok connection…';
    let stripTone = '';
    let dialogStatus = 'Checking connection…';
    let message = session.message || '';
    let messageTone = '';
    let loginLabel = 'Connect TikTok';

    if (status === 'connected') {
      label = `TikTok · @${account}`;
      dot = 'is-ready';
      strip = `Connected as @${account}`;
      stripTone = 'ok';
      dialogStatus = `Connected as @${account}`;
      message = `Verified ${session.checked_at ? relativeTime(session.checked_at) : 'just now'}. Posts go to @${account}.`;
      loginLabel = 'Open TikTok login';
    } else if (status === 'logging_in') {
      label = 'TikTok · sign in in Chrome';
      dot = 'is-warn';
      strip = 'Finish signing in in the Chrome window…';
      stripTone = 'warn';
      dialogStatus = 'Waiting for you to sign in…';
      message = session.message || 'Chrome is open. Sign in to TikTok there.';
      messageTone = 'warn';
      loginLabel = 'Waiting for sign-in…';
    } else if (status === 'not_connected') {
      label = 'TikTok · not connected';
      dot = 'is-off';
      strip = 'Not connected — connect TikTok to schedule';
      stripTone = 'warn';
      dialogStatus = 'Not connected';
      message = session.message || 'Connect TikTok before scheduling.';
      messageTone = 'warn';
    } else if (status === 'error') {
      label = 'TikTok · connection error';
      dot = 'is-warn';
      strip = 'TikTok connection needs attention';
      stripTone = 'bad';
      dialogStatus = 'Connection check failed';
      message = session.message || 'Could not check the TikTok connection.';
      messageTone = 'bad';
    } else {
      dialogStatus = 'Checking connection…';
    }

    const shownAccount = account ? `@${account}` : '';
    refs.accountStripHandle.textContent = shownAccount || 'No TikTok connected';
    refs.tiktokDialogHandle.textContent = shownAccount || 'Not connected';
    if (refs.profileLink) {
      if (account) {
        refs.profileLink.textContent = `@${account} on TikTok`;
        refs.profileLink.href = `https://www.tiktok.com/@${encodeURIComponent(account)}`;
      } else {
        refs.profileLink.textContent = 'TikTok';
        refs.profileLink.href = 'https://www.tiktok.com/';
      }
    }
    refs.tiktokLabel.textContent = label;
    refs.tiktokDot.className = `status-dot ${dot}`.trim();
    refs.tiktokBtn.setAttribute('aria-label', `${label} — open TikTok connection settings`);
    refs.accountStripStatus.textContent = strip;
    refs.accountStripStatus.className = stripTone;
    refs.tiktokDialogStatus.textContent = dialogStatus;
    refs.tiktokDialogMessage.textContent = message;
    refs.tiktokDialogMessage.className = `hint ${messageTone}`.trim();
    refs.tiktokLoginBtn.textContent = loginLabel;
    refs.tiktokLoginBtn.disabled = busy || ['logging_in', 'checking', 'unknown'].includes(status);
    refs.tiktokCheckBtn.disabled = busy || ['logging_in', 'checking', 'unknown'].includes(status);
    refs.tiktokCheckBtn.textContent = status === 'checking' ? 'Checking…' : 'Check connection';
    refs.tiktokResetBtn.disabled = busy || ['logging_in', 'checking'].includes(status);
  }

  function applyTikTokFromResponse(payload) {
    if (payload && payload.tiktok && typeof payload.tiktok === 'object') {
      state.tiktok = {
        account: null, message: '', checked_at: null, busy: false,
        ...state.tiktok, ...payload.tiktok,
      };
      renderTikTokUI();
    }
  }

  function openTikTokDialog() {
    renderTikTokUI();
    if (!refs.tiktokDialog.open) refs.tiktokDialog.showModal();
  }

  async function handleTikTokLogin() {
    if (refs.tiktokLoginBtn.disabled) return;
    try {
      const payload = await api('/api/tiktok/login', { method: 'POST' });
      applyTikTokFromResponse(payload);
    } catch (error) {
      if (!state.stale) toast(error.message || 'Could not open the TikTok login window.', 'error');
    }
  }

  async function handleTikTokCheck() {
    if (refs.tiktokCheckBtn.disabled) return;
    try {
      const payload = await api('/api/tiktok/check', { method: 'POST' });
      applyTikTokFromResponse(payload);
    } catch (error) {
      if (!state.stale) toast(error.message || 'Could not check the TikTok connection.', 'error');
    }
  }

  async function handleTikTokReset() {
    const ok = await confirmDialog({
      title: 'Reset CueFrame’s TikTok session?',
      message: 'This signs CueFrame out of TikTok by deleting its own Chrome profile. Your videos and drafts stay on this PC; you will need to sign in to TikTok again before scheduling.',
      okLabel: 'Reset session',
      cancelLabel: 'Keep it',
    });
    if (!ok) return;
    try {
      const payload = await api('/api/tiktok/reset', { method: 'POST' });
      applyTikTokFromResponse(payload);
      toast('TikTok session cleared.', 'success');
      await refreshSnapshot();
    } catch (error) {
      if (!state.stale) toast(error.message || 'Could not reset the TikTok session.', 'error');
    }
  }

  // ───────────────────────────── Composer state ─────────────────────────────

  function freshComposer() {
    return {
      id: null,
      revision: 0,
      caption: '',
      privacy: 'everyone',
      due: defaultDueValue(),
      media: null,
      dirty: false,
      busy: null,
      phase: null,
      progress: null,
    };
  }

  function mediaFromPost(post) {
    return {
      kind: 'saved',
      url: `/media/${post.id}/video`,
      poster: post.poster ? `/media/${post.id}/poster` : null,
      filename: post.filename || 'video',
      bytes: post.bytes || 0,
      duration: post.duration || 0,
    };
  }

  function releaseMedia(media) {
    if (media && media.kind === 'file' && media.url) {
      try { URL.revokeObjectURL(media.url); } catch (error) { /* already released */ }
    }
  }

  function applyPostFields(target, post) {
    target.caption = post.caption || '';
    target.privacy = PRIVACY_VALUES.includes(post.privacy) ? post.privacy : 'everyone';
    target.due = post.due ? toLocalInput(new Date(post.due * 1000)) : '';
  }

  function adoptPostIntoComposer(target, post) {
    target.id = post.id;
    target.revision = post.revision;
    applyPostFields(target, post);
    target.media = mediaFromPost(post);
    target.dirty = false;
    target.busy = null;
    target.phase = null;
    target.progress = null;
  }

  function composerTitleFor(composer) {
    if (!composer.id) return 'New post';
    const post = state.posts.find((item) => item.id === composer.id);
    return post && ['failed', 'missed'].includes(post.state) ? 'Fix & reschedule' : 'Edit draft';
  }

  // ───────────────────────────── Composer rendering ─────────────────────────────

  function renderMedia() {
    const composer = state.composer;
    if (!composer) return;
    const media = composer.media;
    refs.dropzone.hidden = !!media;
    refs.mediaCard.hidden = !media;
    const video = refs.videoPreview;
    if (!media) {
      if (video.dataset.mediaUrl) {
        try { video.pause(); } catch (error) { /* not playing */ }
        video.removeAttribute('src');
        video.removeAttribute('poster');
        delete video.dataset.mediaUrl;
        try { video.load(); } catch (error) { /* ignore */ }
      }
      refs.mediaName.textContent = '';
      refs.mediaName.removeAttribute('title');
      refs.mediaSize.textContent = '';
      refs.mediaDuration.textContent = '';
      return;
    }
    if (video.dataset.mediaUrl !== media.url) {
      video.dataset.mediaUrl = media.url;
      if (media.poster) video.setAttribute('poster', media.poster);
      else video.removeAttribute('poster');
      video.src = media.url;
      try { video.load(); } catch (error) { /* ignore */ }
    }
    refs.mediaName.textContent = media.filename || 'Video';
    refs.mediaName.title = media.filename || '';
    refs.mediaSize.textContent = formatBytes(media.bytes);
    refs.mediaDuration.textContent = formatDuration(media.duration) || '—';
  }

  function updateComposerMeta() {
    const composer = state.composer;
    if (!composer) return;

    const units = composer.caption.length;
    const overCaption = units > CAPTION_LIMIT;
    refs.captionCount.textContent = `${formatCount(units)} / ${formatCount(CAPTION_LIMIT)}`;
    refs.captionCount.classList.toggle('over', overCaption);
    refs.captionHint.className = 'hint' + (overCaption ? ' bad' : '');

    let dueText;
    let dueClass = 'hint';
    if (!composer.due) {
      dueText = 'Choose when CueFrame should post this video.';
    } else {
      const timestamp = inputToTimestamp(composer.due);
      if (!Number.isFinite(timestamp)) {
        dueText = 'That date does not look right. Pick it again.';
        dueClass = 'hint bad';
      } else if (timestamp < Math.floor(Date.now() / 1000) + 120) {
        dueText = `${formatDateTime(timestamp)} — choose a time at least two minutes from now.`;
        dueClass = 'hint bad';
      } else {
        dueText = `${formatDateTime(timestamp)} — ${relativeTime(timestamp)}`;
      }
    }
    refs.dueHint.textContent = dueText;
    refs.dueHint.className = dueClass;
  }

  function renderBusyState() {
    const composer = state.composer;
    if (!composer) return;
    const busy = !!composer.busy;
    refs.saveBtn.disabled = busy;
    refs.scheduleBtn.disabled = busy;
    refs.newPostBtn.disabled = busy;
    refs.composerFields.inert = busy;
    refs.composerForm.setAttribute('aria-busy', busy ? 'true' : 'false');

    if (composer.busy === 'saving') {
      refs.saveBtnLabel.textContent = composer.phase === 'processing' ? 'Checking video…' : 'Saving…';
    } else if (composer.busy === 'scheduling') {
      refs.saveBtnLabel.textContent = composer.phase === 'handoff' ? 'Saved' : 'Saving…';
    } else {
      refs.saveBtnLabel.textContent = 'Save draft';
    }

    let scheduleText = 'Schedule post';
    if (composer.busy === 'scheduling') {
      if (composer.phase === 'uploading') scheduleText = `Uploading ${composer.progress ?? 0}%`;
      else if (composer.phase === 'processing') scheduleText = 'Checking video…';
      else if (composer.phase === 'handoff') scheduleText = 'Scheduling…';
      else scheduleText = 'Scheduling…';
    }
    refs.scheduleBtnLabel.textContent = scheduleText;

    const showBar = busy && (composer.phase === 'uploading' || composer.phase === 'processing');
    refs.composerProgress.hidden = !showBar;
    if (showBar) {
      const bar = refs.composerProgressBar;
      const fill = bar.firstElementChild;
      if (composer.phase === 'uploading') {
        const percent = clamp(Number(composer.progress) || 0, 0, 100);
        refs.composerProgressLabel.textContent = 'Uploading the video to CueFrame…';
        refs.composerProgressPct.textContent = `${percent}%`;
        bar.classList.remove('is-indeterminate');
        bar.setAttribute('aria-valuenow', String(percent));
        fill.style.width = `${percent}%`;
      } else {
        refs.composerProgressLabel.textContent = 'Upload received — checking the video…';
        refs.composerProgressPct.textContent = '';
        bar.classList.add('is-indeterminate');
        bar.removeAttribute('aria-valuenow');
        fill.style.width = '';
      }
    }
  }

  function applyComposerToDom({ fields = false } = {}) {
    const composer = state.composer;
    if (!composer) return;

    refs.composerTitle.textContent = composerTitleFor(composer);
    refs.newPostBtn.hidden = !composer.id;

    if (fields) {
      refs.caption.value = composer.caption;
      refs.privacy.value = PRIVACY_VALUES.includes(composer.privacy) ? composer.privacy : 'everyone';
      refs.due.value = composer.due || '';
    }

    renderMedia();
    const minimum = toLocalInput(new Date(Math.ceil((Date.now() + 120000) / 60000) * 60000));
    refs.due.min = minimum;
    updateComposerMeta();
    renderBusyState();
  }

  function syncComposerFieldsFromDom() {
    const composer = state.composer;
    if (!composer) return;
    composer.caption = refs.caption.value;
    composer.privacy = PRIVACY_VALUES.includes(refs.privacy.value) ? refs.privacy.value : 'everyone';
    composer.due = refs.due.value;
  }

  function clearComposerError() {
    refs.composerError.hidden = true;
    refs.composerErrorText.textContent = '';
  }

  function focusField(field) {
    const nodes = {
      video: refs.dropzone,
      caption: refs.caption,
      due: refs.due,
      privacy: refs.privacy,
      tiktok: refs.accountStripBtn,
    };
    const node = nodes[field];
    if (node && !node.closest('[hidden]')) {
      try { node.focus(); } catch (error) { /* not focusable */ }
    }
  }

  function showComposerError(problem) {
    const message = typeof problem === 'string' ? problem : problem.message;
    refs.composerErrorText.textContent = message;
    refs.composerError.hidden = false;
    if (typeof problem === 'object' && problem.field) focusField(problem.field);
  }

  // ───────────────────────────── Composer validation & persistence ─────────────────────────────

  function tiktokBlockMessage() {
    const session = state.tiktok || {};
    if (session.status === 'logging_in') return 'Finish signing in to TikTok in the Chrome window first.';
    if (session.status === 'not_connected') return 'Connect TikTok before scheduling.';
    if (session.status === 'error') return session.message || 'The TikTok connection needs attention. Check the connection first.';
    return 'CueFrame is checking your TikTok connection. Try again in a moment.';
  }

  function validateComposer(mode) {
    const composer = state.composer;
    if (!composer) return { message: 'Nothing to save.' };

    if (!composer.media) return { field: 'video', message: 'Choose a video first.' };
    if (composer.caption.length > CAPTION_LIMIT) {
      return { field: 'caption', message: `Shorten the caption to ${formatCount(CAPTION_LIMIT)} characters for TikTok.` };
    }
    if (composer.due) {
      const timestamp = inputToTimestamp(composer.due);
      if (!Number.isFinite(timestamp)) return { field: 'due', message: 'Choose a valid date and time.' };
    }

    if (mode !== 'schedule') return null;

    if (!PRIVACY_VALUES.includes(composer.privacy)) {
      return { field: 'privacy', message: 'Choose who can see this post.' };
    }
    if (!composer.due) return { field: 'due', message: 'Choose when this video should be posted.' };
    const timestamp = inputToTimestamp(composer.due);
    if (!Number.isFinite(timestamp)) return { field: 'due', message: 'Choose a valid date and time.' };
    if (timestamp < Math.floor(Date.now() / 1000) + 120) {
      return { field: 'due', message: 'Choose a time at least two minutes from now.' };
    }
    if (!state.tiktok || state.tiktok.status !== 'connected') {
      return { field: 'tiktok', message: tiktokBlockMessage() };
    }
    return null;
  }

  function buildFormData(composer) {
    const formData = new FormData();
    formData.append('revision', String(composer.revision));
    formData.append('caption', composer.caption);
    formData.append('privacy', composer.privacy);
    let due = '';
    if (composer.due) {
      const timestamp = inputToTimestamp(composer.due);
      if (Number.isFinite(timestamp)) due = String(timestamp);
    }
    formData.append('due', due);
    if (composer.media && composer.media.kind === 'file' && composer.media.file) {
      formData.append('video', composer.media.file, composer.media.filename);
    }
    return formData;
  }

  function adoptSaved(saved) {
    const composer = state.composer;
    if (!composer || !saved) return;
    const oldMedia = composer.media;
    composer.id = saved.id;
    composer.revision = saved.revision;
    applyPostFields(composer, saved);
    composer.media = mediaFromPost(saved);
    if (oldMedia && oldMedia.kind === 'file' && oldMedia.url !== composer.media.url) {
      try { URL.revokeObjectURL(oldMedia.url); } catch (error) { /* ignore */ }
    }
    composer.dirty = false;
  }

  function composerNeedsSave() {
    const composer = state.composer;
    if (!composer) return false;
    if (composer.revision === 0 || composer.dirty) return true;
    const post = state.posts.find((item) => item.id === composer.id);
    return !post || post.state !== 'draft';
  }

  async function persistComposer(busyKind) {
    const composer = state.composer;
    if (!composer || composer.busy) return null;
    const problem = validateComposer('save');
    if (problem) { showComposerError(problem); return null; }

    const hasNewFile = !!(composer.media && composer.media.kind === 'file' && composer.media.file);
    const identifier = composer.id || crypto.randomUUID();
    const formData = buildFormData(composer);

    composer.busy = busyKind;
    composer.phase = hasNewFile ? 'uploading' : 'saving';
    composer.progress = hasNewFile ? 0 : null;
    renderBusyState();

    try {
      const saved = await uploadPost(identifier, formData, hasNewFile ? (phase, percent) => {
        if (!state.composer || state.composer !== composer) return;
        composer.phase = phase === 'processing' ? 'processing' : 'uploading';
        composer.progress = percent;
        renderBusyState();
      } : undefined);

      if (!saved || !saved.id) throw new ApiError('CueFrame did not return the saved post. Check the queue.');
      adoptSaved(saved);
      composer.busy = null;
      composer.phase = null;
      composer.progress = null;
      applyComposerToDom({ fields: true });
      await refreshSnapshot();
      if (state.composer === composer) applyComposerToDom();
      return saved;
    } catch (error) {
      composer.busy = null;
      composer.phase = null;
      composer.progress = null;
      renderBusyState();
      showComposerError({ message: error && error.message ? error.message : 'Could not save this draft.' });
      if (error && error.status === 409) await refreshSnapshot();
      return null;
    }
  }

  async function handleSaveDraft() {
    const composer = state.composer;
    if (!composer || composer.busy) return;
    clearComposerError();
    const problem = validateComposer('save');
    if (problem) { showComposerError(problem); return; }
    if (!composerNeedsSave()) {
      toast('No unsaved changes.', 'info');
      return;
    }
    const saved = await persistComposer('saving');
    if (saved) toast('Draft saved.', 'success');
  }

  async function handleSchedule() {
    const composer = state.composer;
    if (!composer || composer.busy) return;
    clearComposerError();
    const problem = validateComposer('schedule');
    if (problem) { showComposerError(problem); return; }

    if (composerNeedsSave()) {
      const saved = await persistComposer('scheduling');
      if (!saved) return;
    }

    if (state.composer !== composer) return;
    composer.busy = 'scheduling';
    composer.phase = 'handoff';
    composer.progress = null;
    renderBusyState();

    try {
      const queued = await api(`/api/posts/${composer.id}/schedule`, {
        method: 'POST',
        json: { revision: composer.revision },
      });
      const when = queued && queued.due ? formatDateTime(queued.due) : 'your chosen time';
      toast(`Scheduled for ${when}. Keep CueFrame open — it will post to TikTok at that time.`, 'success', 7000);
      resetComposer();
      if (state.filter !== 'all' && state.filter !== 'scheduled') setFilter('all');
      await refreshSnapshot();
    } catch (error) {
      composer.busy = null;
      composer.phase = null;
      renderBusyState();
      showComposerError({ message: error && error.message ? error.message : 'Could not schedule this post.' });
      await refreshSnapshot();
    }
  }

  function resetComposer() {
    const previous = state.composer;
    if (previous) releaseMedia(previous.media);
    state.composer = freshComposer();
    clearComposerError();
    applyComposerToDom({ fields: true });
  }

  function loadPostIntoComposer(post) {
    if (!post || !EDITABLE.has(post.state)) return;
    const current = state.composer;
    if (current && current.busy) {
      toast('Wait for the current upload to finish before switching posts.', 'info');
      return;
    }
    if (current) releaseMedia(current.media);
    const next = freshComposer();
    adoptPostIntoComposer(next, post);
    state.composer = next;
    clearComposerError();
    applyComposerToDom({ fields: true });
    renderQueue();
    if (['failed', 'missed'].includes(post.state) && post.message) showComposerError({ message: post.message });
    try { refs.composer.focus({ preventScroll: true }); } catch (error) { /* ignore */ }
    refs.composer.scrollIntoView({ behavior: prefersReducedMotion() ? 'auto' : 'smooth', block: 'start' });
  }

  function handleComposerInput(event) {
    const composer = state.composer;
    if (!composer || composer.busy) return;
    syncComposerFieldsFromDom();
    composer.dirty = true;
    clearComposerError();
    updateComposerMeta();
  }

  function applyPreset(kind) {
    const composer = state.composer;
    if (!composer || composer.busy) return;
    syncComposerFieldsFromDom();
    const date = presetDate(kind);
    if (!date) return;
    composer.due = toLocalInput(date);
    composer.dirty = true;
    clearComposerError();
    refs.due.value = composer.due;
    updateComposerMeta();
  }

  function acceptFile(file) {
    if (!file) return;
    const composer = state.composer;
    if (!composer) return;
    if (composer.busy) { toast('Wait for the current save to finish.', 'info'); return; }

    const name = file.name || 'video';
    const dot = name.lastIndexOf('.');
    const extension = dot >= 0 ? name.slice(dot).toLowerCase() : '';
    if (!ALLOWED_EXTENSIONS.includes(extension)) {
      toast('Choose an MP4, MOV, M4V, WebM or AVI video.', 'error');
      return;
    }
    if (file.size === 0) {
      toast('That file is empty. Choose a video with content.', 'error');
      return;
    }
    if (file.size > MAX_BYTES) {
      toast('That video is larger than 1 GB. Choose a smaller one.', 'error');
      return;
    }

    releaseMedia(composer.media);
    composer.media = {
      kind: 'file',
      file,
      url: URL.createObjectURL(file),
      poster: null,
      filename: name,
      bytes: file.size,
      duration: null,
    };
    composer.dirty = true;
    clearComposerError();
    applyComposerToDom({ fields: false });
  }

  function handleNewPostClick() {
    const composer = state.composer;
    if (!composer || composer.busy) return;
    if (composer.dirty) {
      confirmDialog({
        title: composer.id ? 'Discard your unsaved changes?' : 'Discard this unsaved post?',
        message: composer.id
          ? 'The saved version of this draft stays in the queue. Your changes since the last save will be lost.'
          : 'The video and details you entered will not be kept.',
        okLabel: 'Discard changes',
        cancelLabel: 'Keep editing',
      }).then((ok) => {
        if (ok) {
          resetComposer();
          try { refs.composer.focus({ preventScroll: true }); } catch (error) { /* ignore */ }
        }
      });
    } else {
      resetComposer();
      try { refs.composer.focus({ preventScroll: true }); } catch (error) { /* ignore */ }
    }
  }

  function reconcileComposerWithSnapshot() {
    const composer = state.composer;
    if (!composer || !composer.id) return;
    const post = state.posts.find((item) => item.id === composer.id);
    if (!post) {
      resetComposer();
      toast('The post you were editing is no longer in the queue.', 'info');
      return;
    }
    if (!EDITABLE.has(post.state)) {
      resetComposer();
      toast('That post can no longer be edited — it has moved on in the queue.', 'info');
      return;
    }
    if (!composer.dirty && post.revision !== composer.revision) adoptPostIntoComposer(composer, post);
  }

  // ───────────────────────────── Queue rendering ─────────────────────────────

  function sortPosts(posts) {
    const rank = (post) => post.state === 'review' ? 0 : ACTIVE.has(post.state) ? 1 : post.state === 'published' ? 3 : 2;
    return [...posts].sort((a, b) => {
      const rankA = rank(a);
      const rankB = rank(b);
      if (rankA !== rankB) return rankA - rankB;
      if (rankA === 0) return b.updated - a.updated;
      if (rankA === 1) return (a.due || Number.MAX_SAFE_INTEGER) - (b.due || Number.MAX_SAFE_INTEGER) || a.id.localeCompare(b.id);
      if (rankA === 2) return b.updated - a.updated;
      return (b.published_at || 0) - (a.published_at || 0) || b.updated - a.updated;
    });
  }

  function visiblePosts() {
    const filter = FILTERS.find((item) => item.id === state.filter) || FILTERS[0];
    return sortPosts(state.posts.filter(filter.test));
  }

  function emptyStateFor(filterId) {
    const copy = EMPTY_COPY[filterId] || EMPTY_COPY.all;
    return mk('div', { class: 'empty-state' },
      mk('div', { class: 'empty-icon' }, icon(copy.icon)),
      mk('h3', { class: 'empty-title' }, copy.title),
      mk('p', { class: 'empty-text' }, copy.text),
    );
  }

  function offlineState() {
    const node = mk('div', { class: 'empty-state' },
      mk('div', { class: 'empty-icon' }, icon('alert')),
      mk('h3', { class: 'empty-title' }, 'Can’t reach CueFrame'),
      mk('p', { class: 'empty-text' }, 'Check that the CueFrame window is still open. This page will reconnect on its own.'),
    );
    node.append(mk('button', { type: 'button', class: 'btn small ghost', dataset: { retry: '' } }, 'Try again'));
    return node;
  }

  function loadingState() {
    return mk('div', { class: 'queue-loading', role: 'status' },
      mk('span', { class: 'spinner', 'aria-hidden': 'true' }),
      mk('span', {}, 'Checking the queue…'),
    );
  }

  function progressBar(value, { indeterminate = false, label = 'Upload progress' } = {}) {
    const bar = mk('div', {
      class: 'progress' + (indeterminate ? ' is-indeterminate' : ''),
      role: 'progressbar',
      'aria-label': label,
      'aria-valuemin': '0',
      'aria-valuemax': '100',
    });
    if (!indeterminate) bar.setAttribute('aria-valuenow', String(clamp(value, 0, 100)));
    const fill = mk('span');
    if (!indeterminate) fill.style.width = `${clamp(value, 0, 100)}%`;
    bar.append(fill);
    return bar;
  }

  function whenEl(post) {
    const when = mk('span', { class: 'when' });
    when.append(icon('calendar'));
    let timestamp = null;
    let mode = 'plain';
    let main = 'No time set';

    if (post.state === 'published') {
      timestamp = post.published_at || null;
      main = timestamp ? `Posted ${formatDateTime(timestamp)}` : 'Posted';
    } else if (post.due) {
      timestamp = post.due;
      main = formatDateTime(timestamp);
      if (ACTIVE.has(post.state)) mode = 'due';
    }
    when.append(document.createTextNode(main));
    if (timestamp) {
      const relative = mode === 'due' ? relativeForDue(timestamp) : relativeTime(timestamp);
      when.append(document.createTextNode(' · '));
      when.append(mk('span', { class: 'when-rel', dataset: { rel: String(timestamp), mode } }, relative));
      try {
        when.title = new Date(timestamp * 1000).toLocaleString(undefined, {
          weekday: 'long', year: 'numeric', month: 'long', day: 'numeric',
          hour: 'numeric', minute: '2-digit', second: '2-digit', timeZoneName: 'short',
        });
      } catch (error) { /* optional tooltip */ }
    }
    return when;
  }

  function postPreviewText(post) {
    const caption = (post.caption || '').replace(/\s+/g, ' ').trim();
    return { text: caption || 'No caption yet', raw: post.caption || '', empty: !caption };
  }

  function queueButton(post, action, label, iconName, variant = '') {
    const pendingKey = `${action}:${post.id}`;
    const pending = state.busy.has(pendingKey);
    const node = mk('button', {
      type: 'button',
      class: `btn small ${variant}`.trim(),
      dataset: { action, id: post.id },
      disabled: pending,
    });
    node.append(icon(iconName), document.createTextNode(pending ? (PENDING_LABEL[action] || label) : label));
    return node;
  }

  function renderPost(post) {
    const meta = STATE_META[post.state] || { label: post.state, tone: 'neutral' };
    const editing = state.composer && state.composer.id === post.id;
    const card = mk('article', {
      class: 'post-card' + (editing ? ' is-editing' : ''),
      dataset: { id: post.id, state: post.state },
    });

    const thumb = mk('div', { class: 'post-thumb' });
    thumb.append(mk('div', { class: 'post-thumb-fallback' }, icon('video')));
    if (post.poster) {
      const image = mk('img', { src: `/media/${post.id}/poster`, alt: '', loading: 'lazy' });
      image.addEventListener('error', () => image.remove());
      thumb.append(image);
    }
    const duration = formatDuration(post.duration);
    if (duration) thumb.append(mk('span', { class: 'duration-badge' }, duration));
    card.append(thumb);

    const body = mk('div', { class: 'post-body' });
    const head = mk('div', { class: 'post-head' });
    head.append(mk('span', { class: `state-chip tone-${meta.tone}${meta.working ? ' is-working' : ''}` }, meta.label));
    if (editing) head.append(mk('span', { class: 'editing-flag' }, 'Editing'));
    head.append(whenEl(post));
    body.append(head);

    const preview = postPreviewText(post);
    const previewNode = mk('p', { class: 'post-preview' + (preview.empty ? ' is-empty' : '') }, preview.text);
    if (preview.raw) previewNode.title = preview.raw;
    body.append(previewNode);

    const metaLine = mk('div', { class: 'post-meta' });
    const platformTag = mk('span', { class: 'platform-tag platform-tiktok' });
    platformTag.append(icon('tiktok'), document.createTextNode('TikTok'));
    metaLine.append(platformTag);
    metaLine.append(mk('span', { class: 'meta-dot' }, '·'));
    const cardAccount = post.account || state.tiktok.account || '';
    metaLine.append(mk('span', {}, cardAccount ? `@${cardAccount}` : 'TikTok account'));
    if (post.filename) {
      metaLine.append(mk('span', { class: 'meta-dot' }, '·'));
      metaLine.append(mk('span', { class: 'meta-file', title: post.filename }, post.filename));
    }
    body.append(metaLine);

    if (post.state === 'publishing') {
      body.append(mk('div', { class: 'work-row' },
        mk('span', { class: 'spinner mini', 'aria-hidden': 'true' }),
        post.message || 'Posting to TikTok through Chrome…',
      ));
    } else if (post.message) {
      const tone = post.state === 'failed' ? 'danger' : ['review', 'missed'].includes(post.state) ? 'warn' : 'info';
      body.append(mk('div', { class: `post-note ${tone}` }, icon('alert'), mk('span', {}, post.message)));
    }

    const actions = mk('div', { class: 'post-actions' });
    if (EDITABLE.has(post.state)) {
      actions.append(queueButton(post, 'edit', ['failed', 'missed'].includes(post.state) ? 'Edit & retry' : 'Edit', 'edit', 'primary-ghost'));
      actions.append(queueButton(post, 'remove', post.state === 'draft' ? 'Delete' : 'Remove', 'trash', 'danger'));
    } else if (post.state === 'scheduled') {
      actions.append(queueButton(post, 'cancel', 'Cancel schedule', 'undo'));
    } else if (post.state === 'review') {
      actions.append(queueButton(post, 'mark-posted', 'Mark as posted', 'check', 'primary-ghost'));
      actions.append(queueButton(post, 'reopen', 'Return to draft…', 'undo'));
      actions.append(queueButton(post, 'remove', 'Remove…', 'trash', 'danger'));
    } else if (post.state === 'published') {
      if (post.link && /^https:\/\//i.test(post.link)) {
        const link = mk('a', { class: 'btn small ghost', href: post.link, target: '_blank', rel: 'noopener noreferrer' });
        link.append(icon('external'), document.createTextNode('View on TikTok'));
        actions.append(link);
      }
      actions.append(queueButton(post, 'remove', 'Remove', 'trash', 'danger'));
    }
    if (actions.childElementCount) body.append(actions);

    card.append(body);
    return card;
  }

  function renderQueue() {
    const counts = {};
    for (const filter of FILTERS) counts[filter.id] = state.posts.filter(filter.test).length;
    for (const tab of refs.tabs) {
      tab.setAttribute('aria-pressed', String(tab.dataset.filter === state.filter));
      const counter = tab.querySelector('.tab-count');
      if (counter) counter.textContent = String(counts[tab.dataset.filter] || 0);
    }

    const list = refs.queueList;
    const scrollTop = list.scrollTop;
    const active = document.activeElement;
    let focusTarget = null;
    if (active && list.contains(active)) {
      if (active.dataset && active.dataset.action) focusTarget = { action: active.dataset.action, id: active.dataset.id };
      else if (active.hasAttribute && active.hasAttribute('data-retry')) focusTarget = { retry: true };
    }

    list.replaceChildren();
    if (!state.loaded) {
      list.append(state.offline ? offlineState() : loadingState());
    } else {
      const visible = visiblePosts();
      if (!visible.length) list.append(emptyStateFor(state.filter));
      else for (const post of visible) list.append(renderPost(post));
    }
    list.scrollTop = scrollTop;

    if (focusTarget) {
      let target = null;
      if (focusTarget.retry) target = list.querySelector('[data-retry]');
      else {
        target = Array.from(list.querySelectorAll('button[data-action]')).find(
          (button) => button.dataset.action === focusTarget.action && button.dataset.id === focusTarget.id,
        );
      }
      if (target && !target.disabled) target.focus({ preventScroll: true });
    }
  }

  function tickRelative() {
    for (const node of $$('.when-rel[data-rel]', refs.queueList)) {
      const timestamp = Number(node.dataset.rel);
      if (!Number.isFinite(timestamp)) continue;
      node.textContent = node.dataset.mode === 'due' ? relativeForDue(timestamp) : relativeTime(timestamp);
    }
  }

  function setFilter(filterId) {
    if (!FILTERS.some((filter) => filter.id === filterId)) return;
    state.filter = filterId;
    refs.queueList.scrollTop = 0;
    renderQueue();
  }

  // ───────────────────────────── Queue actions ─────────────────────────────

  async function cancelPost(post) {
    const ok = await confirmDialog({
      title: 'Cancel this scheduled post?',
      message: 'Nothing has been sent to TikTok yet. CueFrame will return it to your drafts so you can pick a new time.',
      okLabel: 'Cancel schedule',
      cancelLabel: 'Keep it scheduled',
    });
    if (!ok) return;

    const key = `cancel:${post.id}`;
    if (state.busy.has(key)) return;
    state.busy.add(key);
    renderQueue();
    try {
      const updated = await api(`/api/posts/${post.id}/cancel`, {
        method: 'POST',
        json: { revision: post.revision },
      });
      if (!state.stale) {
        if (updated && updated.state === 'draft') toast('Schedule cancelled — the post is back in your drafts.', 'success');
        else if (updated && updated.message) toast(updated.message, 'error');
        else toast('The schedule could not be cancelled. Check the queue.', 'error');
      }
    } catch (error) {
      if (!state.stale) toast(error && error.message ? error.message : 'Could not cancel this post.', 'error');
    } finally {
      state.busy.delete(key);
      await refreshSnapshot();
      renderQueue();
    }
  }

  async function reopenPost(post) {
    const ok = await confirmDialog({
      title: 'Return this post to drafts?',
      message: 'Only continue if you have checked your TikTok profile and this video is not there. If TikTok did post it, scheduling again would post it twice.',
      okLabel: 'I checked — return to draft',
      cancelLabel: 'Leave it in review',
    });
    if (!ok) return;

    const key = `reopen:${post.id}`;
    if (state.busy.has(key)) return;
    state.busy.add(key);
    renderQueue();
    try {
      const updated = await api(`/api/posts/${post.id}/reopen`, {
        method: 'POST',
        json: { revision: post.revision, checked: true },
      });
      if (!state.stale) {
        if (updated && updated.state === 'draft') toast('Returned to drafts. Pick a new time and schedule it again when you are ready.', 'success', 7000);
        else if (updated && updated.message) toast(updated.message, 'error');
      }
    } catch (error) {
      if (!state.stale) toast(error && error.message ? error.message : 'Could not return this post to drafts.', 'error');
    } finally {
      state.busy.delete(key);
      await refreshSnapshot();
      renderQueue();
    }
  }

  async function markPosted(post) {
    const ok = await confirmDialog({
      title: 'Mark this post as posted?',
      message: 'Only do this if you can see this video on your TikTok profile. CueFrame will move the entry to Published.',
      okLabel: 'It is on TikTok',
      cancelLabel: 'Not yet',
    });
    if (!ok) return;

    const key = `mark-posted:${post.id}`;
    if (state.busy.has(key)) return;
    state.busy.add(key);
    renderQueue();
    try {
      const updated = await api(`/api/posts/${post.id}/mark-posted`, {
        method: 'POST',
        json: { revision: post.revision },
      });
      if (!state.stale) {
        if (updated && updated.state === 'published') toast('Marked as posted.', 'success');
        else if (updated && updated.message) toast(updated.message, 'error');
      }
    } catch (error) {
      if (!state.stale) toast(error && error.message ? error.message : 'Could not mark this post as posted.', 'error');
    } finally {
      state.busy.delete(key);
      await refreshSnapshot();
      renderQueue();
    }
  }

  async function removePost(post) {
    let title;
    let message;
    let okLabel;
    let successToast;
    if (post.state === 'review') {
      title = 'Remove from CueFrame?';
      message = 'This only removes the local entry. It does not delete anything from TikTok. Check your TikTok profile first, then remove it only if the entry is settled.';
      okLabel = 'Remove anyway';
      successToast = 'Entry removed from CueFrame. Nothing was changed on TikTok.';
    } else if (post.state === 'published') {
      title = 'Remove from CueFrame?';
      message = `This only removes the entry here and deletes CueFrame’s local copy of “${post.filename}”. The post stays on TikTok.`;
      okLabel = 'Remove entry';
      successToast = 'Entry removed from CueFrame.';
    } else if (['failed', 'missed'].includes(post.state)) {
      title = 'Remove this post?';
      message = 'The entry and its local video will be removed from CueFrame. This cannot be undone.';
      okLabel = 'Remove';
      successToast = 'Post removed.';
    } else {
      title = 'Delete this draft?';
      message = `“${post.filename}” and its saved details will be removed from CueFrame. This cannot be undone.`;
      okLabel = 'Delete draft';
      successToast = 'Draft deleted.';
    }

    const ok = await confirmDialog({ title, message, okLabel, cancelLabel: 'Keep it' });
    if (!ok) return;

    const key = `remove:${post.id}`;
    if (state.busy.has(key)) return;
    const editingThis = state.composer && state.composer.id === post.id;
    if (editingThis) resetComposer();
    state.busy.add(key);
    renderQueue();
    try {
      await api(`/api/posts/${post.id}`, {
        method: 'DELETE',
        json: { revision: post.revision, reviewed: post.state === 'review' },
      });
      if (!state.stale) toast(successToast, 'success');
    } catch (error) {
      if (!state.stale) toast(error && error.message ? error.message : 'Could not remove this post.', 'error');
    } finally {
      state.busy.delete(key);
      await refreshSnapshot();
      renderQueue();
    }
  }

  async function handleQueueAction(action, identifier) {
    const post = state.posts.find((item) => item.id === identifier);
    if (!post) return;
    if (action === 'edit') { loadPostIntoComposer(post); return; }
    if (action === 'cancel') { await cancelPost(post); return; }
    if (action === 'remove') { await removePost(post); return; }
    if (action === 'reopen') { await reopenPost(post); return; }
    if (action === 'mark-posted') { await markPosted(post); return; }
  }

  // ───────────────────────────── Dialogs ─────────────────────────────

  function settleConfirm(value) {
    const resolver = confirmResolver;
    confirmResolver = null;
    if (refs.confirmDialog.open) refs.confirmDialog.close();
    if (resolver) resolver(value);
  }

  function confirmDialog({ title, message, okLabel = 'Confirm', cancelLabel = 'Cancel', tone = 'danger' }) {
    return new Promise((resolve) => {
      if (confirmResolver) {
        const previous = confirmResolver;
        confirmResolver = null;
        previous(false);
      }
      if (refs.confirmDialog.open) refs.confirmDialog.close();
      refs.confirmTitle.textContent = title;
      refs.confirmMessage.textContent = message;
      refs.confirmOkBtn.textContent = okLabel;
      refs.confirmCancelBtn.textContent = cancelLabel;
      refs.confirmOkBtn.className = tone === 'primary' ? 'btn primary' : 'btn danger';
      confirmResolver = resolve;
      refs.confirmDialog.showModal();
      refs.confirmCancelBtn.focus();
    });
  }

  // ───────────────────────────── Snapshot polling ─────────────────────────────

  async function refreshSnapshot() {
    if (state.stale) return;
    if (snapshotInFlight) { snapshotQueued = true; return; }
    snapshotInFlight = true;
    try {
      const data = await api('/api/queue');
      const tiktok = data && data.tiktok && typeof data.tiktok === 'object' ? data.tiktok : { status: 'unknown' };
      const posts = data && Array.isArray(data.posts) ? data.posts : [];
      const key = JSON.stringify({ tiktok, posts });
      const changed = key !== state.snapshotKey;
      const previousStatus = state.tiktok.status;

      state.tiktok = {
        status: 'unknown', account: null, message: '', checked_at: null, busy: false,
        ...tiktok,
      };
      state.posts = posts;
      state.loaded = true;
      state.offline = false;
      state.snapshotKey = key;

      updateBanner();
      updateLiveChip();
      renderTikTokUI();

      if (changed) {
        reconcileComposerWithSnapshot();
        applyComposerToDom();
        renderQueue();
      }

      if (previousStatus === 'logging_in' && state.tiktok.status === 'connected') {
        toast(`TikTok connected as @${state.tiktok.account}.`, 'success', 6000);
      } else if (previousStatus === 'logging_in' && ['not_connected', 'error'].includes(state.tiktok.status) && state.tiktok.message) {
        toast(state.tiktok.message, 'info', 7000);
      }
    } catch (error) {
      if (state.stale) {
        updateLiveChip();
        return;
      }
      state.offline = true;
      updateBanner();
      updateLiveChip();
      if (!state.loaded) renderQueue();
    } finally {
      snapshotInFlight = false;
      if (snapshotQueued) {
        snapshotQueued = false;
        if (!state.stale) refreshSnapshot();
      }
    }
  }

  // ───────────────────────────── Events & init ─────────────────────────────

  function bindEvents() {
    refs.howBtn.addEventListener('click', () => { if (!refs.howDialog.open) refs.howDialog.showModal(); });
    refs.tiktokBtn.addEventListener('click', openTikTokDialog);
    refs.accountStripBtn.addEventListener('click', openTikTokDialog);
    refs.appBannerBtn.addEventListener('click', () => {
      if (state.stale) { window.location.reload(); return; }
      refreshSnapshot();
    });

    refs.tiktokLoginBtn.addEventListener('click', handleTikTokLogin);
    refs.tiktokCheckBtn.addEventListener('click', handleTikTokCheck);
    refs.tiktokResetBtn.addEventListener('click', handleTikTokReset);

    for (const dialog of $$('dialog')) {
      dialog.addEventListener('click', (event) => {
        if (event.target === dialog) { dialog.close(); return; }
        const closer = event.target.closest('[data-close]');
        if (closer && dialog.contains(closer)) dialog.close();
      });
    }

    refs.confirmCancelBtn.addEventListener('click', () => settleConfirm(false));
    refs.confirmOkBtn.addEventListener('click', () => settleConfirm(true));
    refs.confirmDialog.addEventListener('close', () => {
      if (confirmResolver) {
        const resolver = confirmResolver;
        confirmResolver = null;
        resolver(false);
      }
    });

    refs.composerForm.addEventListener('submit', (event) => event.preventDefault());
    refs.composerForm.addEventListener('input', handleComposerInput);
    refs.composerForm.addEventListener('keydown', (event) => {
      if ((event.ctrlKey || event.metaKey) && event.key === 'Enter') {
        event.preventDefault();
        handleSchedule();
      }
    });
    refs.saveBtn.addEventListener('click', handleSaveDraft);
    refs.scheduleBtn.addEventListener('click', handleSchedule);
    refs.newPostBtn.addEventListener('click', handleNewPostClick);

    refs.dropzone.addEventListener('click', () => { refs.videoInput.click(); });
    refs.dropzone.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        refs.videoInput.click();
      }
    });
    refs.dropzone.addEventListener('dragenter', (event) => {
      event.preventDefault();
      refs.dropzone.classList.add('is-dragging');
    });
    refs.dropzone.addEventListener('dragover', (event) => {
      event.preventDefault();
      refs.dropzone.classList.add('is-dragging');
    });
    refs.dropzone.addEventListener('dragleave', (event) => {
      if (!refs.dropzone.contains(event.relatedTarget)) refs.dropzone.classList.remove('is-dragging');
    });
    refs.dropzone.addEventListener('drop', (event) => {
      event.preventDefault();
      event.stopPropagation();
      refs.dropzone.classList.remove('is-dragging');
      const files = event.dataTransfer && event.dataTransfer.files;
      if (files && files.length) {
        if (files.length > 1) toast('Choose one video at a time.', 'info');
        acceptFile(files[0]);
      }
    });
    window.addEventListener('dragover', (event) => {
      if (event.dataTransfer && Array.from(event.dataTransfer.types || []).includes('Files')) event.preventDefault();
    });
    window.addEventListener('drop', (event) => {
      if (event.dataTransfer && Array.from(event.dataTransfer.types || []).includes('Files')) event.preventDefault();
    });

    refs.videoInput.addEventListener('change', () => {
      const file = refs.videoInput.files && refs.videoInput.files[0];
      refs.videoInput.value = '';
      if (file) acceptFile(file);
    });
    refs.replaceVideoBtn.addEventListener('click', () => { refs.videoInput.click(); });
    refs.videoPreview.addEventListener('loadedmetadata', () => {
      const composer = state.composer;
      const media = composer && composer.media;
      if (!media || media.duration) return;
      const seconds = refs.videoPreview.duration;
      if (Number.isFinite(seconds) && seconds > 0) {
        media.duration = seconds;
        refs.mediaDuration.textContent = formatDuration(seconds);
      }
    });

    for (const button of refs.presetButtons) button.addEventListener('click', () => applyPreset(button.dataset.preset));

    for (const tab of refs.tabs) tab.addEventListener('click', () => setFilter(tab.dataset.filter));
    refs.queueList.addEventListener('click', (event) => {
      const retry = event.target.closest('[data-retry]');
      if (retry && refs.queueList.contains(retry)) { refreshSnapshot(); return; }
      const button = event.target.closest('button[data-action]');
      if (button && refs.queueList.contains(button)) handleQueueAction(button.dataset.action, button.dataset.id);
    });

    setInterval(() => {
      if (!state.stale && !document.hidden) refreshSnapshot();
    }, 3000);
    setInterval(() => {
      if (!document.hidden) tickRelative();
    }, 20000);
    document.addEventListener('visibilitychange', () => {
      if (!document.hidden && !state.stale) refreshSnapshot();
    });
    window.addEventListener('beforeunload', (event) => {
      const composer = state.composer;
      if (composer && composer.dirty && !composer.busy) {
        event.preventDefault();
        event.returnValue = '';
      }
    });
  }

  function init() {
    const zone = timezoneLabel();
    if (zone) refs.tzLabel.textContent = `· ${zone}`;
    state.composer = freshComposer();
    bindEvents();
    applyComposerToDom({ fields: true });
    renderTikTokUI();
    updateLiveChip();
    refreshSnapshot();
  }

  init();
})();
