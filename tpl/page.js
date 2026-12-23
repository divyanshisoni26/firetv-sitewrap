// Injected into every page (browser build: navigation helpers; all builds: noPip).
// build.sh replaces __ACCENT__ and embeds this file in MainActivity as PAGE_JS.
// Each call from the app is: PAGE_JS + ";window.__sw.<fn>(...)" and the result string is returned.
(function () {
  if (window.__sw && window.__sw.v === 3) return;
  var ACCENT = '__ACCENT__';
  var sw = window.__sw = { v: 3 };
  var FOCUSABLE = 'a[href],button,input:not([type=hidden]),select,textarea,iframe,video,summary,' +
    '[role=button],[role=link],[role=tab],[role=menuitem],[role=menuitemradio],[role=option],[role=switch],[role=checkbox],[role=radio],' +
    '[tabindex]:not([tabindex="-1"]),[contenteditable=""],[contenteditable=true],[data-sw]';
  var OVERLAY = '[role=dialog],[aria-modal=true],[role=menu],[role=listbox],dialog[open]';
  var ARROWS = { ArrowUp: 1, ArrowDown: 1, ArrowLeft: 1, ArrowRight: 1, Up: 1, Down: 1, Left: 1, Right: 1 };
  sw.letKeysUntil = 0;   // set when the app deliberately sends an arrow key on to the page
  sw.appNav = false;     // browser build: the app navigates everywhere, not just in video players

  // When the app is navigating (browser build, or a video player on screen), arrow keys must not
  // reach the site's own handlers: players use Left/Right to skip 10 s and Up/Down for volume.
  function editable(t) {
    if (!t || !t.tagName) return false;
    var tag = t.tagName.toUpperCase();
    return t.isContentEditable || tag === 'TEXTAREA' || (tag === 'INPUT' && !/^(range|checkbox|radio|button|submit|reset|image|file|color)$/i.test(t.type || ''));
  }
  function guard(e) {
    if (!ARROWS[e.key] && [37, 38, 39, 40].indexOf(e.keyCode) < 0) return;
    if (Date.now() < sw.letKeysUntil) return;          // the app sent this key on purpose
    if (!sw.appNav && !playerOnScreen()) return;        // the site's own navigation
    e.stopImmediatePropagation();
    if (!editable(e.target)) e.preventDefault();
    console.log('[sw] blocked ' + e.type + ' ' + e.key + ' on ' + ((e.target && e.target.tagName) || '?') + ' trusted=' + e.isTrusted);
  }
  ['keydown', 'keyup', 'keypress'].forEach(function (t) { window.addEventListener(t, guard, true); });

  // Report seeks to the app's log (adb logcat -s sitewrap), to find where unexpected skips come from.
  sw.lastAction = '';
  document.addEventListener('seeking', function (e) {
    var v = e.target;
    console.log('[sw] seek to ' + Math.round(v.currentTime) + 's after "' + sw.lastAction + '" ' + Math.round(Date.now() - (sw.lastActionAt || 0)) + 'ms ago');
  }, true);
  function act(name) { sw.lastAction = name; sw.lastActionAt = Date.now(); }

  function style() {
    if (document.getElementById('sw-st')) return;
    var st = document.createElement('style');
    st.id = 'sw-st';
    st.textContent =
      '[data-sw-focus]{outline:4px solid ' + ACCENT + '!important;outline-offset:3px!important;' +
      'box-shadow:0 0 0 3px rgba(0,0,0,.55),0 0 22px 4px ' + ACCENT + '!important;border-radius:10px!important;' +
      'transition:box-shadow .15s,outline-color .15s!important}' +
      '[aria-label*="picture in picture" i],[aria-label*="picture-in-picture" i],[title*="picture in picture" i],' +
      '[title*="picture-in-picture" i],[aria-label="pip" i],[title="pip" i],[data-sw-pip]{display:none!important}';
    (document.head || document.documentElement).appendChild(st);
  }

  // Picture-in-picture does not work inside an Android WebView: switch it off and hide its buttons.
  sw.noPip = function () {
    try {
      Object.defineProperty(document, 'pictureInPictureEnabled', { configurable: true, get: function () { return false; } });
      HTMLVideoElement.prototype.requestPictureInPicture = function () {
        return Promise.reject(new DOMException('Picture-in-picture is not available', 'NotSupportedError'));
      };
    } catch (e) {}
    style();
    var v = document.querySelectorAll('video');
    for (var i = 0; i < v.length; i++) { v[i].disablePictureInPicture = true; v[i].setAttribute('disablepictureinpicture', ''); }
    var b = document.querySelectorAll('button,[role=button]');
    for (var j = 0; j < b.length; j++) {
      var t = (b[j].textContent || '').trim();
      if (/^pip$/i.test(t) || /picture.?in.?picture/i.test(t)) b[j].setAttribute('data-sw-pip', '1');
    }
    return 'ok';
  };

  // Make things that only look clickable (cursor: pointer) focusable.
  sw.sweep = function () {
    style();
    sw.noPip();
    var seen = window.__swSeen = window.__swSeen || new WeakSet();
    var els = document.querySelectorAll('div,span,li,img,svg,i,p,label,section,article,figure,h1,h2,h3,h4');
    var n = 0;
    for (var j = 0; j < els.length && n < 2000; j++) {
      var x = els[j];
      if (seen.has(x)) continue;
      seen.add(x); n++;
      if (x.tabIndex >= 0 || x.closest('a,button,[data-sw],[role=button],[role=link]')) continue;
      if (getComputedStyle(x).cursor === 'pointer') { x.setAttribute('tabindex', '0'); x.setAttribute('data-sw', '1'); }
    }
    return 'ok';
  };

  function rect(e) { return e.getBoundingClientRect(); }

  function shown(e, r) {
    if (r.width < 4 || r.height < 4 || e.disabled || e.hasAttribute('data-sw-pip')) return false;
    var s = getComputedStyle(e);
    if (s.visibility === 'hidden' || s.display === 'none' || s.pointerEvents === 'none') return false;
    // On screen: skip it if something unrelated covers its centre (e.g. a menu that is open on top).
    var x = (r.left + r.right) / 2, y = (r.top + r.bottom) / 2;
    if (x >= 0 && y >= 0 && x < innerWidth && y < innerHeight) {
      var hit = document.elementFromPoint(x, y);
      if (hit && hit !== e && !e.contains(hit) && !hit.contains(e)) {
        var hs = hit.closest(FOCUSABLE);
        if (!hs || (!hs.contains(e) && !e.contains(hs))) return false;
      }
    }
    return true;
  }

  // Is a video player on screen (a visible <video> covering a good part of the screen)?
  function playerOnScreen() {
    var v = document.querySelectorAll('video');
    for (var i = 0; i < v.length; i++) {
      var r = rect(v[i]);
      var w = Math.min(r.right, innerWidth) - Math.max(r.left, 0), h = Math.min(r.bottom, innerHeight) - Math.max(r.top, 0);
      if (w > 0 && h > 0 && w * h > innerWidth * innerHeight * 0.25) return true;
    }
    return false;
  }

  // Tell a video player the "mouse" moved, so it shows its controls. Only while a player is on
  // screen: elsewhere, sites treat it as hovering and open preview pop-ups over the cards.
  function wake(x, y, target) {
    if (!playerOnScreen()) return;
    x = Math.min(Math.max(x, 1), innerWidth - 2); y = Math.min(Math.max(y, 1), innerHeight - 2);
    var t = target || document.elementFromPoint(x, y) || document.body;
    var opts = { bubbles: true, cancelable: true, clientX: x, clientY: y, view: window };
    try { t.dispatchEvent(window.PointerEvent ? new PointerEvent('pointermove', opts) : new MouseEvent('mousemove', opts)); } catch (e) {}
    try { t.dispatchEvent(new MouseEvent('mousemove', opts)); } catch (e) {}
  }

  function openOverlay() {
    var o = document.querySelectorAll(OVERLAY), open = null;
    for (var i = 0; i < o.length; i++) {
      var r = rect(o[i]);
      if (r.width > 4 && r.height > 4 && getComputedStyle(o[i]).visibility !== 'hidden' && o[i].querySelector(FOCUSABLE)) open = o[i];
    }
    return open;
  }

  // While a video plays, let go of the selected player button after a few idle seconds so the
  // player can fade its controls out (many keep them up while one of their buttons has focus).
  // The next arrow press brings the controls back on the same button without moving.
  var idleTimer = null;
  sw.parked = null;
  function anyPlaying() {
    var v = document.querySelectorAll('video');
    for (var i = 0; i < v.length; i++) if (!v[i].paused && !v[i].ended) return true;
    return false;
  }
  function armIdle() {
    clearTimeout(idleTimer);
    idleTimer = setTimeout(park, 3500);
  }
  function park() {
    var f = document.querySelector('[data-sw-focus]');
    if (!f || !playerOnScreen()) return;
    if (!anyPlaying()) { armIdle(); return; }   // paused: keep the controls, check again later
    sw.parked = f;
    mark(null);
    try { f.blur(); } catch (e) {}
    // tell the player the "mouse" left
    var r = rect(f), opts = { bubbles: true, cancelable: true, clientX: r.left, clientY: r.top, relatedTarget: null, view: window };
    try { f.dispatchEvent(new MouseEvent('mouseout', opts)); } catch (e) {}
    try { if (window.PointerEvent) f.dispatchEvent(new PointerEvent('pointerout', opts)); } catch (e) {}
    for (var n = f; n && n !== document.documentElement; n = n.parentElement) {
      try { n.dispatchEvent(new MouseEvent('mouseleave', { bubbles: false, relatedTarget: null })); } catch (e) {}
      try { if (window.PointerEvent) n.dispatchEvent(new PointerEvent('pointerleave', { bubbles: false })); } catch (e) {}
    }
    if (document.activeElement && document.activeElement !== document.body) try { document.activeElement.blur(); } catch (e) {}
  }

  function current() {
    var a = document.querySelector('[data-sw-focus]');
    var f = document.activeElement;
    if (f && f !== document.body && f !== document.documentElement && (!a || f !== a && !a.contains(f))) a = f;
    if (a && (!document.contains(a) || rect(a).width < 1)) a = null;   // removed or hidden (e.g. a menu that closed)
    return a;
  }

  function mark(e) {
    var old = document.querySelectorAll('[data-sw-focus]');
    for (var i = 0; i < old.length; i++) old[i].removeAttribute('data-sw-focus');
    if (e) e.setAttribute('data-sw-focus', '1');
  }

  function focusEl(e) {
    if (e.tabIndex < 0 && !e.hasAttribute('tabindex')) { e.setAttribute('tabindex', '0'); e.setAttribute('data-sw', '1'); }
    try { e.focus({ preventScroll: true }); } catch (x) { e.focus(); }
    mark(e);
    var r = rect(e);
    if (r.top < 60 || r.bottom > innerHeight - 60 || r.left < 0 || r.right > innerWidth)
      e.scrollIntoView({ block: 'center', inline: 'center', behavior: 'smooth' });
    r = rect(e);
    wake((r.left + r.right) / 2, (r.top + r.bottom) / 2, e);
  }

  // Move focus to the nearest item in direction d ('u','d','l','r').
  // Returns 'moved', 'scrolled', 'none' or 'pass' (a text box wants Left/Right itself).
  sw.nav = function (d) {
    style();
    act('nav ' + d);
    var a = current();
    // Controls were faded out: the first press only brings them back, on the same button.
    if (!a && sw.parked && document.contains(sw.parked) && playerOnScreen()) {
      var p = sw.parked; sw.parked = null;
      focusEl(p); armIdle();
      return 'moved';
    }
    sw.parked = null;
    if (a && editable(a) && (d === 'l' || d === 'r')) { sw.letKeysUntil = Date.now() + 600; return 'pass'; }
    var vw = innerWidth, vh = innerHeight;
    if (a) { var ar = rect(a); wake((ar.left + ar.right) / 2, (ar.top + ar.bottom) / 2, a); } else wake(vw / 2, vh / 2);

    var ov = openOverlay();
    if (ov && a && !ov.contains(a)) { sw.prev = a; a = null; }   // a menu opened: go into it
    var all = document.querySelectorAll(FOCUSABLE), pool = [], inside = [], big = [];
    for (var i = 0; i < all.length; i++) {
      var e = all[i];
      if (e === a || (a && e.contains(a))) continue;   // itself, or a container around it
      if (ov && !ov.contains(e)) continue;               // while a menu is open, stay inside it
      var r = rect(e);
      if (!shown(e, r)) continue;
      var item = { e: e, r: r };
      // Screen-sized things (a player area, the <video> itself) are a last resort: buttons come first.
      if (r.width * r.height > vw * vh * 0.4) { if (!e.querySelector(FOCUSABLE)) big.push(item); continue; }
      if (a && a.contains(e)) inside.push(item); else pool.push(item);
    }
    if (!pool.length && !inside.length && (!a || rect(a).width * rect(a).height <= vw * vh * 0.4)) pool = big;

    // Start line: the focused item, or (focused wrapper / nothing focused) the edge we enter from.
    var c, from = a ? rect(a) : ov ? rect(ov) : { left: 0, right: vw, top: 0, bottom: vh };
    if (!a || inside.length) {
      if (inside.length) pool = inside;
      var ex = d === 'l' ? from.right : from.left, ey = d === 'u' ? from.bottom : from.top;
      c = (d === 'd' || d === 'u') ? { left: from.left, right: from.right, top: ey, bottom: ey } : { left: ex, right: ex, top: from.top, bottom: from.bottom };
    } else c = from;
    var cx = (c.left + c.right) / 2, cy = (c.top + c.bottom) / 2;

    var best = null, bs = 1e15, bp = 0;
    for (var k = 0; k < pool.length; k++) {
      var q = pool[k].r, px = (q.left + q.right) / 2, py = (q.top + q.bottom) / 2, p, o;
      // allowed overlap with the current item on the axis we move along (items in the same row/column don't count)
      var th = Math.min(q.bottom - q.top, c.bottom - c.top) * 0.5, tw = Math.min(q.right - q.left, c.right - c.left) * 0.5;
      if (d === 'd') { if (py <= cy + 4 || q.top < c.bottom - th) continue; p = Math.max(0, q.top - c.bottom); o = Math.max(0, q.left - c.right, c.left - q.right); }
      else if (d === 'u') { if (py >= cy - 4 || q.bottom > c.top + th) continue; p = Math.max(0, c.top - q.bottom); o = Math.max(0, q.left - c.right, c.left - q.right); }
      else if (d === 'r') { if (px <= cx + 4 || q.left < c.right - tw) continue; p = Math.max(0, q.left - c.right); o = Math.max(0, q.top - c.bottom, c.top - q.bottom); }
      else { if (px >= cx - 4 || q.right > c.left + tw) continue; p = Math.max(0, c.left - q.right); o = Math.max(0, q.top - c.bottom, c.top - q.bottom); }
      if (p > vh * 2.5) continue;
      // distance along the direction, plus a heavy penalty for being off to the side
      var s = p + o * 3 + (o > 0 ? 40 : 0) + Math.abs((d === 'd' || d === 'u') ? px - cx : py - cy) * 0.05;
      if (s < bs) { bs = s; bp = p; best = pool[k].e; }
    }
    if (best && (bp < vh * 0.95 || !a)) { focusEl(best); if (playerOnScreen()) armIdle(); return 'moved'; }

    var dy = d === 'd' ? vh * 0.45 : d === 'u' ? -vh * 0.45 : 0, dx = d === 'r' ? vw * 0.45 : d === 'l' ? -vw * 0.45 : 0;
    var y0 = scrollY, x0 = scrollX;
    window.scrollBy({ top: dy, left: dx, behavior: 'smooth' });
    return (dy > 0 && innerHeight + y0 < document.documentElement.scrollHeight - 2) || (dy < 0 && y0 > 0) ||
      (dx > 0 && innerWidth + x0 < document.documentElement.scrollWidth - 2) || (dx < 0 && x0 > 0) ? 'scrolled' : 'none';
  };

  // Arrow key from the remote. Returns what nav() returns, or 'site' (send the key to the site's own navigation).
  sw.key = function (d, appNav) {
    sw.appNav = !!appNav;
    if (appNav || playerOnScreen()) { sw.letKeysUntil = 0; return sw.nav(d); }
    sw.letKeysUntil = Date.now() + 600;
    return 'site';
  };
  // Centre from the remote: in a video player (or browser build) the app clicks; otherwise 'site'.
  sw.ok = function (appNav) {
    sw.appNav = !!appNav;
    if (!appNav && playerOnScreen() && !document.querySelector('[data-sw-focus]') && sw.parked && document.contains(sw.parked)) {
      var p = sw.parked; sw.parked = null; focusEl(p); armIdle(); return 'clicked';   // just show the controls
    }
    if (appNav || (playerOnScreen() && document.querySelector('[data-sw-focus]'))) return sw.center();
    return 'site';
  };

  function toggleVideo() {
    var a = document.querySelectorAll('video'), v = null;
    for (var i = 0; i < a.length; i++) if (!a[i].paused) { v = a[i]; break; }
    if (!v) v = a[0];
    if (!v) return null;
    if (v.paused) { v.play(); return 'played'; }
    v.pause(); return 'paused';
  }

  // Centre: returns 'tap:x,y' (screen pixels for the app to tap, a real user tap), 'played'/'paused', or 'pass'.
  sw.center = function () {
    act('center');
    if (playerOnScreen()) armIdle();
    var f = current();
    if (!f) return toggleVideo() || 'pass';
    var tag = (f.tagName || '').toUpperCase();
    if (tag === 'VIDEO') { if (f.paused) { f.play(); return 'played'; } f.pause(); return 'paused'; }
    var r = rect(f);
    if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) { f.scrollIntoView({ block: 'center' }); r = rect(f); }
    var x = Math.min(Math.max((r.left + r.right) / 2, r.left + 2), innerWidth - 2);
    var y = Math.min(Math.max((r.top + r.bottom) / 2, r.top + 2), innerHeight - 2);
    // Something else on top of the item (e.g. a pop-up): click the item itself instead of tapping.
    var hit = document.elementFromPoint(x, y);
    if (hit && hit !== f && !f.contains(hit) && !hit.contains(f)) { f.click(); return 'clicked'; }
    wake(x, y, f);
    var vv = window.visualViewport, scale = (vv ? vv.scale : 1) * (window.devicePixelRatio || 1);
    var ox = vv ? vv.offsetLeft : 0, oy = vv ? vv.offsetTop : 0;
    return 'tap:' + Math.round((x - ox) * scale) + ',' + Math.round((y - oy) * scale);
  };

  // Back: close an open site menu / dialog first. Returns 'closed' or 'no'.
  sw.back = function () {
    var open = openOverlay();
    var fs = document.fullscreenElement || document.webkitFullscreenElement;
    if (fs) { try { (document.exitFullscreen || document.webkitExitFullscreen).call(document); } catch (e) {} return 'closed'; }
    if (!open) return 'no';
    var t = document.activeElement || document.body;
    var ev = { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true };
    try { t.dispatchEvent(new KeyboardEvent('keydown', ev)); t.dispatchEvent(new KeyboardEvent('keyup', ev)); } catch (e) {}
    try { document.dispatchEvent(new KeyboardEvent('keydown', ev)); } catch (e) {}
    var close = open.querySelector('[aria-label*="close" i],[title*="close" i],button.close,.close,[data-dismiss]');
    if (close) close.click();
    setTimeout(function () {
      var p = sw.prev;
      if (p && document.contains(p) && rect(p).width > 0 && !current()) focusEl(p);
    }, 200);
    return 'closed';
  };
})();
