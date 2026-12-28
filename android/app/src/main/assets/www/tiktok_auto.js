(async function () {
  'use strict';
  if (window.__cueAutoRunning) return;
  window.__cueAutoRunning = true;

  var job = window.__cueFrameJob || {};
  var caption = String(job.caption || '');
  var captionNeedle = caption.replace(/\s+/g, ' ').trim().toLowerCase().slice(0, 32);
  var labels = { everyone: 'Everyone', friends: 'Friends', private: 'Only you' };
  var wanted = labels[job.privacy] || 'Everyone';
  var MEDIA_URL = '/__cueframe_video__';
  var clicked = false;
  var lastProgress = -1;
  var uploadStartedAt = 0;

  function sleep(ms) { return new Promise(function (resolve) { window.setTimeout(resolve, ms); }); }
  function stage(text) { try { CuePostBridge.stage(String(text)); } catch (e) {} }
  function reportProgress(percent) {
    var value = Math.max(0, Math.min(100, Math.round(Number(percent) || 0)));
    if (value === lastProgress) return;
    lastProgress = value;
    try { CuePostBridge.progress(value); } catch (e) {}
  }
  function done(result) { try { CuePostBridge.done(JSON.stringify(result)); } catch (e) {} }
  function failure(message, kind) { var error = new Error(message); error.kind = kind || ''; return error; }
  function isLogin() { return location.pathname === '/login' || location.pathname.indexOf('/login') === 0; }
  function text() { return (document.body && document.body.innerText) || ''; }
  function norm(value) { return String(value || '').replace(/\s+/g, ' ').trim(); }
  function hideTours() {
    if (document.getElementById('cf-no-joyride')) return;
    var style = document.createElement('style');
    style.id = 'cf-no-joyride';
    style.textContent = '#react-joyride-portal, .react-joyride__overlay, .react-joyride__tooltip '
      + '{ display: none !important; pointer-events: none !important; }';
    var root = document.head || document.documentElement;
    if (root) root.appendChild(style);
  }
  function rectVisible(el) {
    if (!el) return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }
  function visibleButton(labelsWanted) {
    var names = Array.isArray(labelsWanted) ? labelsWanted : [labelsWanted];
    var buttons = Array.prototype.slice.call(document.querySelectorAll('button,[role="button"]'));
    for (var i = buttons.length - 1; i >= 0; i--) {
      var b = buttons[i];
      var label = (b.innerText || b.textContent || '').replace(/\s+/g, ' ').trim();
      if (names.indexOf(label) >= 0 && rectVisible(b)
          && b.getAttribute('aria-disabled') !== 'true' && !b.disabled) return b;
    }
    return null;
  }
  function editor() { return document.querySelector('div.public-DraftEditor-content'); }
  function editorText() {
    var e = editor();
    return e ? (e.innerText || e.textContent || '') : '';
  }

  try {
    if (isLogin()) {
      throw failure("TikTok isn't signed in. Sign in to TikTok in CueFrame, then retry this post.", 'not_connected');
    }
    stage('Starting automatic post…');
    hideTours();
    try {
      console.log('CueFrame layout viewport ' + window.innerWidth + 'x' + window.innerHeight
        + ' dpr=' + window.devicePixelRatio);
    } catch (e) {}

    // 1. The upload box (or a login redirect).
    var deadline = Date.now() + 90000;
    while (Date.now() < deadline) {
      hideTours();
      if (isLogin()) {
        throw failure("TikTok isn't signed in. Sign in to TikTok in CueFrame, then retry this post.", 'not_connected');
      }
      if (document.querySelector('input[type=file]')) break;
      await sleep(350);
    }
    if (!document.querySelector('input[type=file]')) {
      if (isLogin()) {
        throw failure("TikTok isn't signed in. Sign in to TikTok in CueFrame, then retry this post.", 'not_connected');
      }
      throw failure("TikTok Studio's upload box did not appear. Check your internet connection and try again.", '');
    }

    // 2. If TikTok kept a previous unsaved upload in this WebView, start clean.
    deadline = Date.now() + 3000;
    while (Date.now() < deadline) {
      var body = text();
      var hasUnsavedPrompt = body.indexOf('Continue editing') >= 0
        && (body.indexOf("wasn\u2019t saved") >= 0 || body.indexOf("wasn't saved") >= 0);
      if (hasUnsavedPrompt) {
        var discardButton = visibleButton('Discard');
        if (discardButton) {
          discardButton.click();
          await sleep(250);
          continue;
        }
      }
      break;
    }

    // 3. Load the app-private video into the page and hand it to TikTok's file input.
    //    Android WebView never calls onShowFileChooser for a script-triggered click
    //    (Chromium requires a real user activation), so do not click the input. Fetch our
    //    own same-origin media URL (streamed by TikTokAutoPoster) into a File, assign it
    //    and dispatch the same input/change events a real file choice produces.
    stage('Preparing the video for TikTok…');
    var fileInput = document.querySelector('input[type=file]');
    if (!fileInput) {
      throw failure("TikTok Studio's upload box did not appear. Check your internet connection and try again.", '');
    }
    var cueFile = null;
    try {
      var mediaResponse = await fetch(MEDIA_URL + '?t=' + Date.now(),
        { cache: 'no-store', credentials: 'same-origin' });
      if (!mediaResponse.ok) throw new Error('HTTP ' + mediaResponse.status);
      var mediaBlob = await mediaResponse.blob();
      if (!mediaBlob || mediaBlob.size <= 0) throw new Error('empty video');
      var mediaMime = String(job.mime || '');
      if (mediaMime.indexOf('video/') !== 0) {
        mediaMime = (mediaBlob.type && mediaBlob.type.indexOf('video/') === 0)
          ? mediaBlob.type : 'video/mp4';
      }
      cueFile = new File([mediaBlob], String(job.videoName || 'cueframe-video.mp4'),
        { type: mediaMime, lastModified: Date.now() });
      console.log('CueFrame prepared video ' + cueFile.size + ' bytes');
    } catch (mediaError) {
      console.log('CueFrame media load failed: ' + (mediaError && mediaError.message));
      throw failure('Could not load the saved video into TikTok Studio. Nothing was posted; try again.', '');
    }
    if (typeof DataTransfer === 'undefined') {
      throw failure("This phone's WebView cannot prepare the video for TikTok. Update Android System WebView, then try again.", '');
    }
    stage('Uploading the video to TikTok…');
    uploadStartedAt = Date.now();
    try {
      var transfer = new DataTransfer();
      transfer.items.add(cueFile);
      fileInput.files = transfer.files;
      reportProgress(1);
      fileInput.dispatchEvent(new Event('input', { bubbles: true }));
      fileInput.dispatchEvent(new Event('change', { bubbles: true }));
      console.log('CueFrame handed ' + cueFile.name + ' (' + cueFile.size + ' bytes) to TikTok Studio');
    } catch (injectError) {
      console.log('CueFrame file handoff failed: ' + (injectError && injectError.message));
      throw failure('Could not hand the video to TikTok Studio. Nothing was posted; try again.', '');
    }

    // TikTok should react to the file quickly. Fail with a useful message instead of
    // waiting the full upload timeout at 1% if the page ignored the file.
    var started = false;
    var startDeadline = Date.now() + 20000;
    while (Date.now() < startDeadline) {
      hideTours();
      if (isLogin()) {
        throw failure("TikTok isn't signed in. Sign in to TikTok in CueFrame, then retry this post.", 'not_connected');
      }
      if (document.querySelector('[data-e2e="upload_status_container"]')
          || editor()
          || /uploading\b|uploaded\b|upload failed|processing video/i.test(text())) {
        started = true;
        break;
      }
      await sleep(400);
    }
    if (!started) {
      throw failure("TikTok Studio didn't start the upload. Nothing was posted; try again.", '');
    }

    deadline = Date.now() + 300000;
    var uploaded = false;
    while (Date.now() < deadline) {
      hideTours();
      if (isLogin()) {
        throw failure("TikTok isn't signed in. Sign in to TikTok in CueFrame, then retry this post.", 'not_connected');
      }
      body = text();
      if (body.indexOf('Turn on automatic content checks?') >= 0) {
        var cancelButton = visibleButton('Cancel');
        if (cancelButton) cancelButton.click();
      }
      var statusEl = document.querySelector('[data-e2e="upload_status_container"]');
      var status = statusEl ? (statusEl.innerText || '') : '';
      var low = status.toLowerCase();
      var percentMatch = low.match(/(\d{1,3})\s*%/);
      if (percentMatch) {
        reportProgress(Number(percentMatch[1]));
      } else if (statusEl) {
        var bar = statusEl.querySelector('[role="progressbar"], progress');
        if (bar) {
          var now = bar.getAttribute('aria-valuenow') || bar.getAttribute('value');
          if (now != null && !isNaN(Number(now))) reportProgress(Number(now));
        }
      }
      if (low.indexOf('uploaded') >= 0 && low.indexOf('uploading') < 0 && low.indexOf('left') < 0) {
        uploaded = true;
        break;
      }
      if (low.indexOf('upload failed') >= 0 || body.indexOf("Couldn't upload video") >= 0) {
        throw failure('TikTok could not upload the video. Try again.', '');
      }
      await sleep(500);
    }
    if (!uploaded) throw failure('TikTok did not finish receiving the video in time. Try again.', '');
    var uploadMs = Math.max(0, Date.now() - uploadStartedAt);
    reportProgress(100);
    await sleep(250);

    // 4. Caption through Draft.js. Playwright's editor.fill() on desktop reduced to
    //    select-all + insertText for the contenteditable editor.
    stage('Writing the caption…');
    deadline = Date.now() + 30000;
    while (Date.now() < deadline && !editor()) await sleep(200);
    if (!editor()) throw failure("TikTok Studio's caption field did not appear. Try again.", '');
    var captionOk = false;
    for (var attempt = 0; attempt < 3 && !captionOk; attempt++) {
      var currentEditor = editor();
      currentEditor.focus();
      try {
        document.execCommand('selectAll', false, null);
        if (caption.length) document.execCommand('insertText', false, caption);
        else document.execCommand('delete', false, null);
      } catch (e) {}
      await sleep(200);
      captionOk = norm(editorText()) === norm(caption);
      if (!captionOk) await sleep(200);
    }
    if (!captionOk) {
      throw failure('Could not write the caption into TikTok. Nothing was posted; try again.', '');
    }

    // 5. Audience / visibility.
    stage('Setting who can see this post…');
    var holder = document.querySelector('[data-e2e="video_visibility_container"]');
    if (!holder) {
      throw failure("TikTok Studio's visibility control did not appear. Nothing was posted; try again.", '');
    }
    if ((holder.innerText || '').indexOf(wanted) < 0) {
      var trigger = holder.querySelector('button,[role="button"],[tabindex]');
      if (!trigger) {
        throw failure('Could not open TikTok’s visibility menu. Nothing was posted; try again.', '');
      }
      trigger.click();
      await sleep(250);
      var options = Array.prototype.slice.call(document.querySelectorAll('[role="option"],li,[role="menuitem"],[role="radio"]'));
      var option = null;
      for (var i = options.length - 1; i >= 0; i--) {
        var optionLabel = (options[i].innerText || '').trim();
        if (optionLabel.indexOf(wanted) === 0 && rectVisible(options[i])) { option = options[i]; break; }
      }
      if (!option) {
        throw failure('Could not set TikTok visibility to “' + wanted + '”. Nothing was posted.', '');
      }
      option.click();
      await sleep(250);
    }
    holder = document.querySelector('[data-e2e="video_visibility_container"]');
    if (!holder || (holder.innerText || '').indexOf(wanted) < 0) {
      throw failure('Could not set TikTok visibility to “' + wanted + '”. Nothing was posted.', '');
    }
    if (norm(editorText()) !== norm(caption)) {
      throw failure('TikTok lost the caption before posting. Nothing was posted; try again.', '');
    }

    // 6. Post.
    stage('Posting to TikTok…');
    deadline = Date.now() + 30000;
    var button = null;
    while (Date.now() < deadline) {
      button = document.querySelector('[data-e2e="post_video_button"]');
      if (button) break;
      await sleep(200);
    }
    if (!button) throw failure("TikTok Studio's Post button did not appear. Nothing was posted; try again.", '');
    deadline = Date.now() + 30000;
    while (Date.now() < deadline) {
      var busy = button.disabled || button.getAttribute('aria-disabled') === 'true'
        || button.getAttribute('data-loading') === 'true';
      if (!busy) break;
      await sleep(200);
    }
    if (button.disabled || button.getAttribute('aria-disabled') === 'true'
        || button.getAttribute('data-loading') === 'true') {
      throw failure('TikTok is not ready to publish this video yet. Try again.', '');
    }
    clicked = true;
    try { CuePostBridge.clicked(); } catch (e) {}
    button.click();

    // 7. Wait for TikTok's confirmation.
    stage('Confirming on TikTok…');
    deadline = Date.now() + 120000;
    var confirmed = false;
    while (Date.now() < deadline) {
      await sleep(450);
      if (isLogin()) {
        throw failure('TikTok asked you to sign in again after Post was clicked. Check your TikTok profile before trying again.', 'not_connected');
      }
      var href = location.href;
      var pageText = text().toLowerCase();
      if (href.indexOf('/tiktokstudio/content') >= 0 || pageText.indexOf('video published') >= 0) {
        confirmed = true;
        break;
      }
      if (pageText.indexOf("couldn't post") >= 0 || pageText.indexOf("couldn't upload") >= 0
          || pageText.indexOf('something went wrong') >= 0 || pageText.indexOf('failed to post') >= 0) {
        throw failure('TikTok reported that the post failed. Check your profile before trying again.', '');
      }
    }
    if (!confirmed) {
      throw failure('TikTok did not confirm the post in time. Check your TikTok profile before trying again.', '');
    }

    // 8. Best effort: find the new Studio row matched by caption and save its link.
    stage('Checking the new post on TikTok…');
    var link = '';
    var note = '';
    if (captionNeedle) {
      var linkDeadline = Date.now() + 2500;
      while (Date.now() < linkDeadline) {
        var anchors = Array.prototype.slice.call(document.querySelectorAll("a[href*='/video/']"));
        for (var ai = 0; ai < anchors.length && ai < 30; ai++) {
          var anchor = anchors[ai];
          var p = anchor;
          var rowText = '';
          for (var depth = 0; depth < 14 && p; depth++) {
            if (p.getAttribute && p.getAttribute('data-tt') === 'components_RowLayout_FlexRow') {
              rowText = p.innerText || '';
              break;
            }
            p = p.parentElement;
          }
          if (!rowText) continue;
          var rowLower = norm(rowText).toLowerCase();
          if (rowLower.indexOf(captionNeedle) >= 0) {
            var linkValue = anchor.getAttribute('href') || '';
            if (linkValue) {
              link = linkValue.indexOf('http') === 0 ? linkValue
                : 'https://www.tiktok.com' + (linkValue.charAt(0) === '/' ? '' : '/') + linkValue;
            }
            if (rowLower.indexOf('under review') >= 0) note = 'TikTok is reviewing this post before it is public.';
            break;
          }
        }
        if (link) break;
        await sleep(350);
      }
    }
    done({ ok: true, link: link, note: note, uploadMs: uploadMs });
  } catch (error) {
    done({
      ok: false,
      error: (error && error.message) ? error.message : 'TikTok posting failed. Try again.',
      kind: (error && error.kind) || '',
      clicked: clicked
    });
  }
})();
