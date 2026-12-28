(function () {
  'use strict';

  var state = {
    me: null,
    csrf: '',
    authMode: 'login',
    channels: [],
    posting: false,
    refreshedAt: 0
  };

  function byId(id) { return document.getElementById(id); }
  var els = {
    authView: byId('auth-view'), appView: byId('app-view'),
    tabLogin: byId('tab-login'), tabRegister: byId('tab-register'),
    authTitle: byId('auth-title'), authSub: byId('auth-sub'),
    authForm: byId('auth-form'), authEmail: byId('auth-email'), authPassword: byId('auth-password'),
    authError: byId('auth-error'), authSubmit: byId('auth-submit'), authFine: byId('auth-fine'),
    userEmail: byId('user-email'), signoutBtn: byId('signout-btn'),
    composerForm: byId('composer-form'), composerChannel: byId('composer-channel'),
    composerNote: byId('composer-note'), video: byId('video'), caption: byId('caption'),
    captionCount: byId('caption-count'), captionNote: byId('caption-note'), due: byId('due'),
    dueHint: byId('due-hint'), composerError: byId('composer-error'), composerStatus: byId('composer-status'),
    scheduleBtn: byId('schedule-btn'), composerReset: byId('composer-reset'),
    queueList: byId('queue-list'), queueError: byId('queue-error'), refreshAllBtn: byId('refresh-all-btn'),
    bufferBadge: byId('buffer-badge'), bufferConnected: byId('buffer-connected'),
    bufferAccount: byId('buffer-account'), bufferWorkspace: byId('buffer-workspace'),
    bufferForm: byId('buffer-form'), bufferKey: byId('buffer-key'), bufferError: byId('buffer-error'),
    bufferDiscoverBtn: byId('buffer-discover-btn'), bufferChannelsWrap: byId('buffer-channels-wrap'),
    bufferChannel: byId('buffer-channel'), bufferChannelNote: byId('buffer-channel-note'),
    bufferConnectBtn: byId('buffer-connect-btn'), bufferDisconnectBtn: byId('buffer-disconnect-btn'),
    accountEmail: byId('account-email'), passwordForm: byId('password-form'),
    currentPassword: byId('current-password'), newPassword: byId('new-password'),
    passwordError: byId('password-error'), passwordStatus: byId('password-status'),
    deletePassword: byId('delete-password'), deleteError: byId('delete-error'), deleteAccountBtn: byId('delete-account-btn'),
    toast: byId('toast')
  };

  function show(element, visible) { element.hidden = !visible; }
  function showError(element, message) {
    if (!message) { element.hidden = true; element.textContent = ''; return; }
    element.textContent = message;
    element.hidden = false;
  }
  function showStatus(element, message) {
    if (!message) { element.hidden = true; element.textContent = ''; return; }
    element.textContent = message;
    element.hidden = false;
  }
  var toastTimer = null;
  function toast(message, ms) {
    els.toast.textContent = message;
    els.toast.hidden = false;
    if (toastTimer) window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(function () { els.toast.hidden = true; }, ms || 3600);
  }

  function formatWhen(ms) {
    if (!ms) return '';
    var d = new Date(ms);
    return d.toLocaleString(undefined, { weekday: 'short', month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });
  }
  function formatBytes(n) {
    n = Number(n) || 0;
    if (n < 1024) return n + ' B';
    if (n < 1024 * 1024) return (n / 1024).toFixed(0) + ' KB';
    if (n < 1024 * 1024 * 1024) return (n / (1024 * 1024)).toFixed(1) + ' MB';
    return (n / (1024 * 1024 * 1024)).toFixed(2) + ' GB';
  }
  function toLocalInput(ms) {
    var d = new Date(ms);
    function p(v) { return String(v).padStart(2, '0'); }
    return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + 'T' + p(d.getHours()) + ':' + p(d.getMinutes());
  }
  function hashtagCount(value) {
    var matches = String(value || '').match(/(?:^|\s)#[\w]+/gu);
    return matches ? matches.length : 0;
  }
  function node(tag, className, text) {
    var el = document.createElement(tag);
    if (className) el.className = className;
    if (text !== undefined && text !== null) el.textContent = text;
    return el;
  }

  function setCsrf(value) { state.csrf = value || ''; }
  function applyMe(data) {
    state.me = data;
    setCsrf(data.csrf);
    els.userEmail.textContent = data.user.email;
    els.accountEmail.textContent = data.user.email;
    show(els.userEmail, true);
    show(els.signoutBtn, true);
    renderBuffer(data.buffer);
    updateComposer();
  }

  function api(path, options) {
    options = options || {};
    var headers = new Headers(options.headers || {});
    var method = (options.method || 'GET').toUpperCase();
    if (method !== 'GET' && method !== 'HEAD') headers.set('X-CSRF-Token', state.csrf);
    if (options.json !== undefined) {
      headers.set('Content-Type', 'application/json');
      options.body = JSON.stringify(options.json);
    }
    options.headers = headers;
    options.credentials = 'same-origin';
    return fetch(path, options).then(function (response) {
      return response.text().then(function (text) {
        var data = {};
        try { data = text ? JSON.parse(text) : {}; } catch (e) { data = {}; }
        if (response.status === 401) {
          showAuth();
          throw new Error(data.error || 'Sign in again.');
        }
        if (!response.ok) {
          var error = new Error(data.error || 'Request failed. Try again.');
          error.data = data;
          error.status = response.status;
          throw error;
        }
        return data;
      });
    });
  }

  function showAuth() {
    state.me = null;
    setCsrf('');
    show(els.appView, false);
    show(els.authView, true);
    show(els.userEmail, false);
    show(els.signoutBtn, false);
    els.toast.hidden = true;
  }

  function showApp(me) {
    state.me = me;
    show(els.authView, false);
    show(els.appView, true);
    applyMe(me);
    if (!els.due.value) els.due.value = toLocalInput(Date.now() + 3600_000);
    renderDueHint();
    loadPosts();
  }

  // ── auth ────────────────────────────────────────────────────────────
  function setAuthMode(mode) {
    state.authMode = mode;
    var login = mode === 'login';
    els.tabLogin.classList.toggle('selected', login);
    els.tabRegister.classList.toggle('selected', !login);
    els.tabLogin.setAttribute('aria-selected', login ? 'true' : 'false');
    els.tabRegister.setAttribute('aria-selected', login ? 'false' : 'true');
    els.authTitle.textContent = login ? 'Welcome back' : 'Create your account';
    els.authSub.textContent = login
      ? 'Sign in to manage your Buffer-backed TikTok queue.'
      : 'Email and password only. You will connect Buffer next.';
    els.authPassword.autocomplete = login ? 'current-password' : 'new-password';
    els.authSubmit.textContent = login ? 'Sign in' : 'Create account';
    els.authFine.textContent = login
      ? 'New here? Create an account, then connect Buffer in Settings.'
      : 'Passwords need at least 10 characters. You can change yours later under Security.';
    showError(els.authError, '');
  }
  els.tabLogin.addEventListener('click', function () { setAuthMode('login'); });
  els.tabRegister.addEventListener('click', function () { setAuthMode('register'); });

  els.authForm.addEventListener('submit', function (event) {
    event.preventDefault();
    showError(els.authError, '');
    var email = els.authEmail.value.trim();
    var password = els.authPassword.value;
    if (!email || !password) { showError(els.authError, 'Enter your email and password.'); return; }
    if (state.authMode === 'register' && password.length < 10) {
      showError(els.authError, 'Use a password of at least 10 characters.');
      return;
    }
    els.authSubmit.disabled = true;
    els.authSubmit.textContent = state.authMode === 'login' ? 'Signing in…' : 'Creating account…';
    api('/api/' + state.authMode, { method: 'POST', json: { email: email, password: password } })
      .then(function (data) {
        els.authPassword.value = '';
        showApp(data);
      })
      .catch(function (error) { showError(els.authError, error.message); })
      .finally(function () {
        els.authSubmit.disabled = false;
        setAuthMode(state.authMode);
      });
  });

  els.signoutBtn.addEventListener('click', function () {
    api('/api/logout', { method: 'POST' }).then(function () {
      showAuth();
      setAuthMode('login');
      toast('Signed out.');
    }).catch(function (error) { toast(error.message); });
  });

  // ── Buffer connection ───────────────────────────────────────────────
  function renderBuffer(buffer) {
    var connected = !!(buffer && buffer.connected);
    els.bufferBadge.textContent = connected ? 'CONNECTED' : 'NOT CONNECTED';
    els.bufferBadge.classList.toggle('ok', connected);
    els.bufferBadge.classList.toggle('bad', !connected);
    show(els.bufferConnected, connected);
    show(els.bufferForm, !connected);
    if (connected) {
      els.bufferAccount.textContent = buffer.accountLabel || buffer.channelName || '@channel';
      els.bufferWorkspace.textContent = buffer.workspace ? ('Workspace: ' + buffer.workspace) : 'Connected through Buffer';
    }
    if (!connected) {
      els.bufferChannelsWrap.hidden = true;
      els.bufferChannel.innerHTML = '';
      state.channels = [];
    }
  }
  function updateComposer() {
    var connected = !!(state.me && state.me.buffer && state.me.buffer.connected);
    els.composerChannel.textContent = connected ? (state.me.buffer.accountLabel || 'Buffer channel') : 'No Buffer channel';
    els.composerChannel.classList.toggle('ok', connected);
    els.composerChannel.classList.toggle('warn', !connected);
    els.scheduleBtn.disabled = !connected || state.posting;
    els.composerNote.textContent = connected
      ? 'Scheduled posts go straight to Buffer. CueFrame Cloud relays your video, deletes its temporary copy immediately, and keeps only post metadata.'
      : 'Connect Buffer under Settings first. Each web user needs their own Buffer account with a TikTok channel.';
    updateCaption();
  }
  function updateCaption() {
    var value = els.caption.value || '';
    var tags = hashtagCount(value);
    els.captionCount.textContent = value.length.toLocaleString() + ' / 2,200';
    els.captionNote.textContent = tags > 5
      ? ('Buffer allows up to 5 hashtags; this caption has ' + tags + '.')
      : ('Buffer’s TikTok limit: 2,200 characters and up to 5 hashtags (' + tags + ' used).');
  }
  els.caption.addEventListener('input', updateCaption);

  els.bufferForm.addEventListener('submit', function (event) {
    event.preventDefault();
    showError(els.bufferError, '');
    var key = els.bufferKey.value.trim();
    if (!key) { showError(els.bufferError, 'Paste a Buffer API key first.'); return; }
    els.bufferDiscoverBtn.disabled = true;
    els.bufferDiscoverBtn.textContent = 'Checking Buffer…';
    api('/api/buffer/discover', { method: 'POST', json: { apiKey: key } })
      .then(function (data) {
        state.channels = Array.isArray(data.channels) ? data.channels : [];
        els.bufferChannel.innerHTML = '';
        state.channels.forEach(function (channel, index) {
          var option = document.createElement('option');
          option.value = channel.id;
          var label = (channel.name || channel.displayName || 'TikTok channel') + (channel.workspace ? ' · ' + channel.workspace : '');
          if (channel.issue) label += ' — ' + channel.issue;
          option.textContent = label;
          option.disabled = !!channel.issue;
          els.bufferChannel.appendChild(option);
          if (index === 0 && !channel.issue) els.bufferChannel.value = channel.id;
        });
        els.bufferChannelsWrap.hidden = false;
        updateChannelNote();
        toast('Found ' + state.channels.length + ' TikTok channel' + (state.channels.length === 1 ? '' : 's') + ' in Buffer.');
      })
      .catch(function (error) { showError(els.bufferError, error.message); })
      .finally(function () {
        els.bufferDiscoverBtn.disabled = false;
        els.bufferDiscoverBtn.textContent = 'Find my TikTok channels';
      });
  });
  function updateChannelNote() {
    var channel = state.channels.find(function (c) { return c.id === els.bufferChannel.value; });
    if (channel && channel.issue) {
      showError(els.bufferChannelNote, channel.issue);
      els.bufferConnectBtn.disabled = true;
    } else {
      showError(els.bufferChannelNote, '');
      els.bufferConnectBtn.disabled = !channel;
    }
  }
  els.bufferChannel.addEventListener('change', updateChannelNote);

  els.bufferConnectBtn.addEventListener('click', function () {
    showError(els.bufferError, '');
    var key = els.bufferKey.value.trim();
    var channelId = els.bufferChannel.value;
    if (!key || !channelId) { showError(els.bufferError, 'Choose a Buffer TikTok channel first.'); return; }
    els.bufferConnectBtn.disabled = true;
    els.bufferConnectBtn.textContent = 'Connecting…';
    api('/api/buffer/connect', { method: 'POST', json: { apiKey: key, channelId: channelId } })
      .then(function (data) {
        els.bufferKey.value = '';
        els.bufferChannelsWrap.hidden = true;
        els.bufferChannel.innerHTML = '';
        state.channels = [];
        if (state.me) state.me.buffer = data.buffer;
        renderBuffer(data.buffer);
        updateComposer();
        toast('Buffer connected.');
      })
      .catch(function (error) { showError(els.bufferError, error.message); })
      .finally(function () {
        els.bufferConnectBtn.disabled = false;
        els.bufferConnectBtn.textContent = 'Connect this channel';
      });
  });

  els.bufferDisconnectBtn.addEventListener('click', function () {
    if (!window.confirm('Disconnect Buffer? Posts already scheduled in Buffer will stay there; cancel them in Buffer if needed.')) return;
    api('/api/buffer/disconnect', { method: 'POST' }).then(function () {
      if (state.me) state.me.buffer = { connected: false };
      renderBuffer({ connected: false });
      updateComposer();
      toast('Buffer disconnected.');
    }).catch(function (error) { toast(error.message); });
  });

  // ── composer ────────────────────────────────────────────────────────
  function renderDueHint() {
    if (!els.due.value) { els.dueHint.textContent = 'Choose a time at least two minutes from now.'; return; }
    var ms = new Date(els.due.value).getTime();
    if (isNaN(ms)) { els.dueHint.textContent = 'Choose a valid date and time.'; return; }
    els.dueHint.textContent = ms < Date.now() + 120_000
      ? 'Choose a time at least two minutes from now.'
      : ('Buffer will publish at ' + formatWhen(ms) + ' (' + new Date(ms).toLocaleTimeString() + ' local).');
  }
  els.due.addEventListener('input', renderDueHint);
  els.due.addEventListener('change', renderDueHint);

  els.composerForm.addEventListener('submit', function (event) {
    event.preventDefault();
    showError(els.composerError, '');
    showStatus(els.composerStatus, '');
    if (state.posting) return;
    if (!state.me || !state.me.buffer || !state.me.buffer.connected) {
      showError(els.composerError, 'Connect Buffer first.');
      return;
    }
    var file = els.video.files && els.video.files[0];
    if (!file) { showError(els.composerError, 'Choose a video first.'); return; }
    var caption = els.caption.value.replace(/\r\n/g, '\n').trim();
    if (caption.length > 2200) { showError(els.composerError, 'Shorten the caption to 2,200 characters for Buffer.'); return; }
    if (hashtagCount(caption) > 5) { showError(els.composerError, 'Buffer allows up to 5 hashtags per TikTok caption.'); return; }
    var dueMs = new Date(els.due.value).getTime();
    if (isNaN(dueMs)) { showError(els.composerError, 'Choose a valid date and time.'); return; }
    if (dueMs < Date.now() + 120_000) { showError(els.composerError, 'Choose a time at least two minutes from now.'); return; }
    if (state.me.limits && file.size > state.me.limits.maxVideoMb * 1024 * 1024) {
      showError(els.composerError, 'Videos on CueFrame Cloud are limited to ' + state.me.limits.maxVideoMb + ' MB.');
      return;
    }
    state.posting = true;
    els.scheduleBtn.disabled = true;
    els.scheduleBtn.textContent = 'Uploading…';
    showStatus(els.composerStatus, 'Uploading your video to CueFrame Cloud…');
    var form = new FormData();
    form.append('video', file, file.name);
    form.append('caption', caption);
    form.append('due_at', String(dueMs));
    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/posts');
    xhr.withCredentials = true;
    xhr.setRequestHeader('X-CSRF-Token', state.csrf);
    xhr.upload.onprogress = function (progress) {
      if (progress.lengthComputable) {
        var percent = Math.min(99, Math.round(progress.loaded / progress.total * 100));
        showStatus(els.composerStatus, 'Uploading your video to CueFrame Cloud… ' + percent + '%');
        els.scheduleBtn.textContent = 'Uploading… ' + percent + '%';
      }
    };
    xhr.onerror = function () {
      showError(els.composerError, 'The upload was interrupted. Check your connection and try again.');
    };
    xhr.onload = function () {
      var data = {};
      try { data = JSON.parse(xhr.responseText || '{}'); } catch (e) { data = {}; }
      if (xhr.status === 401) { showAuth(); return; }
      if (xhr.status >= 200 && xhr.status < 300) {
        els.video.value = '';
        els.caption.value = '';
        updateCaption();
        toast('Scheduled in Buffer for ' + formatWhen(dueMs) + '.');
        showStatus(els.composerStatus, 'Scheduled. Buffer will publish it at ' + formatWhen(dueMs) + '.');
        loadPosts();
      } else {
        if (data.review) loadPosts();
        showError(els.composerError, data.error || 'The video could not be scheduled. Check Buffer and try again.');
        showStatus(els.composerStatus, data.review ? 'The post was saved under Needs review. Check Buffer before retrying.' : '');
      }
    };
    xhr.onloadend = function () {
      state.posting = false;
      els.scheduleBtn.disabled = !(state.me && state.me.buffer && state.me.buffer.connected);
      els.scheduleBtn.textContent = 'Upload & schedule via Buffer';
    };
    xhr.send(form);
  });

  els.composerReset.addEventListener('click', function () {
    els.video.value = '';
    els.caption.value = '';
    showError(els.composerError, '');
    showStatus(els.composerStatus, '');
    updateCaption();
  });

  // ── queue ───────────────────────────────────────────────────────────
  var STATUS_LABELS = { scheduled: 'Scheduled', posted: 'Posted', failed: 'Failed', review: 'Needs review' };
  function renderQueue(posts) {
    els.queueList.innerHTML = '';
    if (!posts || !posts.length) {
      var empty = node('div', 'empty');
      empty.appendChild(node('strong', '', 'Nothing scheduled yet'));
      empty.appendChild(document.createTextNode('Upload a video above and choose a time. Buffer will handle the publishing.'));
      els.queueList.appendChild(empty);
      return;
    }
    posts.forEach(function (post) {
      var card = node('div', 'post-card');
      var top = node('div', 'post-top');
      var chip = node('span', 'status-chip status-' + (post.status || 'review'), STATUS_LABELS[post.status] || post.status || 'Unknown');
      var time = node('span', 'muted', formatWhen(post.dueAt));
      top.appendChild(chip);
      top.appendChild(time);
      card.appendChild(top);
      card.appendChild(node('p', 'post-caption', post.caption || '(no caption)'));
      var meta = node('div', 'post-meta');
      meta.appendChild(node('span', '', (post.videoName || 'video') + ' · ' + formatBytes(post.videoSize)));
      if (post.channelName) meta.appendChild(node('span', '', '· ' + post.channelName));
      card.appendChild(meta);
      if (post.message) card.appendChild(node('p', 'post-message', post.message));
      if (post.link) {
        var link = node('a', 'post-message', 'View on TikTok ↗');
        link.href = post.link;
        link.target = '_blank';
        link.rel = 'noopener';
        card.appendChild(link);
      }
      var actions = node('div', 'post-actions');
      if (post.bufferPostId && (post.status === 'scheduled' || post.status === 'review')) {
        actions.appendChild(actionButton('refresh', 'Refresh', post.id));
      }
      if (post.status === 'scheduled' && post.bufferPostId) {
        actions.appendChild(actionButton('cancel', 'Cancel', post.id));
      }
      if (post.status !== 'scheduled' || !post.bufferPostId) {
        actions.appendChild(actionButton('delete', 'Delete local entry', post.id));
      }
      card.appendChild(actions);
      els.queueList.appendChild(card);
    });
  }
  function actionButton(action, label, id) {
    var button = document.createElement('button');
    button.type = 'button';
    button.className = 'btn btn-ghost';
    button.dataset.action = action;
    button.dataset.id = id;
    button.textContent = label;
    return button;
  }
  function loadPosts() {
    return api('/api/posts').then(function (data) {
      renderQueue(data.posts || []);
      showError(els.queueError, '');
      state.refreshedAt = Date.now();
    }).catch(function (error) {
      if (state.me) showError(els.queueError, error.message);
    });
  }
  els.refreshAllBtn.addEventListener('click', function () {
    showError(els.queueError, '');
    els.refreshAllBtn.disabled = true;
    els.refreshAllBtn.textContent = 'Refreshing…';
    api('/api/posts/refresh-all', { method: 'POST' }).then(function (data) {
      renderQueue(data.posts || []);
      if (data.errors && data.errors.length) {
        showError(els.queueError, 'Some posts could not be refreshed: ' + data.errors[0].error);
      }
      toast(data.errors && data.errors.length ? 'Refreshed with some errors.' : 'Queue refreshed from Buffer.');
    }).catch(function (error) { showError(els.queueError, error.message); }).finally(function () {
      els.refreshAllBtn.disabled = false;
      els.refreshAllBtn.textContent = 'Refresh from Buffer';
    });
  });
  els.queueList.addEventListener('click', function (event) {
    var button = event.target.closest('button[data-action]');
    if (!button) return;
    var id = button.dataset.id;
    var action = button.dataset.action;
    showError(els.queueError, '');
    if (action === 'refresh') {
      button.disabled = true;
      button.textContent = 'Refreshing…';
      api('/api/posts/' + encodeURIComponent(id) + '/refresh', { method: 'POST' }).then(function (data) {
        if (data.note) { showError(els.queueError, data.note); loadPosts(); return; }
        loadPosts().then(function () { toast('Status refreshed.'); });
      }).catch(function (error) { showError(els.queueError, error.message); loadPosts(); });
      return;
    }
    if (action === 'cancel') {
      if (!window.confirm('Cancel this Buffer post? It will be removed from your Buffer queue and will not publish.')) return;
      button.disabled = true;
      api('/api/posts/' + encodeURIComponent(id) + '/cancel', { method: 'POST' }).then(function () {
        toast('Cancelled in Buffer.');
        loadPosts();
      }).catch(function (error) { showError(els.queueError, error.message); loadPosts(); });
      return;
    }
    if (action === 'delete') {
      if (!window.confirm('Remove this local entry? This does not change anything in Buffer or TikTok.')) return;
      button.disabled = true;
      api('/api/posts/' + encodeURIComponent(id), { method: 'DELETE' }).then(function () {
        toast('Local entry removed.');
        loadPosts();
      }).catch(function (error) { showError(els.queueError, error.message); loadPosts(); });
    }
  });

  // ── password change ─────────────────────────────────────────────────
  els.passwordForm.addEventListener('submit', function (event) {
    event.preventDefault();
    showError(els.passwordError, '');
    showStatus(els.passwordStatus, '');
    var current = els.currentPassword.value;
    var next = els.newPassword.value;
    if (!current || next.length < 10) { showError(els.passwordError, 'Enter your current password and a new password of at least 10 characters.'); return; }
    api('/api/account/password', { method: 'POST', json: { current: current, new: next } }).then(function () {
      els.currentPassword.value = '';
      els.newPassword.value = '';
      showStatus(els.passwordStatus, 'Password changed.');
    }).catch(function (error) { showError(els.passwordError, error.message); });
  });
  els.deleteAccountBtn.addEventListener('click', function () {
    showError(els.deleteError, '');
    var password = els.deletePassword.value;
    if (!password) { showError(els.deleteError, 'Enter your password to confirm.'); return; }
    if (!window.confirm('Delete your CueFrame Cloud account and local post records? Posts already scheduled in Buffer will NOT be cancelled there.')) return;
    els.deleteAccountBtn.disabled = true;
    api('/api/account/delete', { method: 'POST', json: { password: password } }).then(function () {
      els.deletePassword.value = '';
      showAuth();
      setAuthMode('login');
      toast('Account deleted.', 4200);
    }).catch(function (error) {
      showError(els.deleteError, error.message);
      els.deleteAccountBtn.disabled = false;
    });
  });

  // ── boot ────────────────────────────────────────────────────────────
  function init() {
    setAuthMode('login');
    els.due.value = toLocalInput(Date.now() + 3600_000);
    renderDueHint();
    updateCaption();
    api('/api/me').then(function (data) {
      showApp(data);
    }).catch(function () {
      showAuth();
    });
  }
  init();
})();
