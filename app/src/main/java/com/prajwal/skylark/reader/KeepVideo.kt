package com.prajwal.skylark.reader

/**
 * Keeps a website's own video on screen while its article is read. When a video that is playing scrolls out of view it
 * moves to the top of the page, and it goes back to its place when that comes into view again.
 *
 * Given `true`, it also starts the article's own video, silently, and shows it at once wherever it sits on the page.
 */
internal const val KEEP_VIDEO = """(function (begin) {
  if (window.__keepVideo) { if (begin) window.__keepVideo(); return; }
  var players = /youtube(-nocookie)?\.com\/embed|player\.vimeo\.com|dailymotion\.com|players\.brightcove|cdn\.jwplayer|content\.jwplatform|fast\.wistia|streamable\.com|player\.twitch\.tv/i;
  var box = null, seat = null, spacer = null, going = null, kept = null, button = null, pinned = false, eager = false;
  function rect(e) { return e.getBoundingClientRect(); }
  function big(e) { var r = rect(e); return r.width >= innerWidth * .55 && r.height >= 120; }
  function advert(e) { return !!e.closest('aside, [class*="advert" i], [class*="-ad-" i], [id^="ad-" i], [data-ad]'); }
  // A site's own buttons live in boxes drawn round the video, so take the whole player and not just the picture.
  function whole(v) {
    var best = v, a = rect(v);
    for (var p = v.parentElement; p && p !== document.body; p = p.parentElement) {
      var b = rect(p);
      if (Math.abs(b.width - a.width) > 4 || b.height - a.height > 64 || a.height - b.height > 4) break;
      best = p;
    }
    return best;
  }
  var watch = new IntersectionObserver(function (seen) {
    seen.forEach(function (e) {
      if (!pinned && e.target === box && e.intersectionRatio < .35 && (e.boundingClientRect.top < 0 || eager) && going()) pin();
      else if (pinned && e.target === seat && e.intersectionRatio > .5) unpin();
    });
  }, { threshold: [0, .2, .35, .5, .65, 1] });
  function onTop(e) { try { e.setAttribute('popover', 'manual'); e.showPopover(); } catch (x) { e.removeAttribute('popover'); } }
  function style(e, s) { for (var k in s) e.style.setProperty(k, String(s[k]), 'important'); }
  function pin() {
    var r = rect(box), ratio = Math.min(2.4, Math.max(.8, r.width / r.height)), w = innerWidth, h = w / ratio;
    if (h > innerHeight * .45) { h = innerHeight * .45; w = h * ratio; }
    kept = box.getAttribute('style');
    if (seat === spacer) spacer.style.height = r.height + 'px';
    pinned = true;
    // The browser's top layer, so that nothing the site does to the boxes around it can clip or cover it.
    onTop(box);
    style(box, { position: 'fixed', top: 0, left: (innerWidth - w) / 2 + 'px', right: 'auto', bottom: 'auto', width: w + 'px', height: h + 'px', 'max-width': 'none', 'max-height': 'none',
      'min-width': 0, 'min-height': 0, margin: 0, padding: 0, border: 0, 'z-index': 2147483646, background: '#000', transform: 'none', opacity: 1, overflow: 'hidden' });
    button = document.createElement('button');
    button.textContent = '\u00d7'; button.setAttribute('aria-label', 'Close video');
    document.body.appendChild(button); onTop(button);
    style(button, { position: 'fixed', top: h + 8 + 'px', right: '10px', left: 'auto', bottom: 'auto', width: '38px', height: '38px', margin: 0, padding: 0, border: 0, 'border-radius': '50%',
      background: 'rgba(22,27,34,.82)', color: '#fff', font: '24px/38px sans-serif', 'text-align': 'center', 'z-index': 2147483647 });
    button.onclick = function () { var v = box.tagName === 'VIDEO' ? box : box.querySelector('video'); if (v) v.pause(); going = function () { return false; }; unpin(); };
    watch.disconnect(); watch.observe(seat);
  }
  function unpin() {
    pinned = false;
    try { box.hidePopover(); } catch (x) {}
    box.removeAttribute('popover');
    if (kept === null) box.removeAttribute('style'); else box.setAttribute('style', kept);
    if (spacer) spacer.style.height = '0px';
    if (button) { button.remove(); button = null; }
    watch.disconnect(); watch.observe(box);
  }
  function follow(v, test) {
    if (pinned && box && box.contains(v)) { going = test; return; }
    var b = whole(v);
    if (b === box) { going = test; watch.disconnect(); watch.observe(pinned ? seat : box); return; }
    if (pinned) unpin();
    watch.disconnect();
    if (spacer) { spacer.remove(); spacer = null; }
    box = b; going = test;
    var p = getComputedStyle(b).position;
    // A player laid over a box that holds its shape leaves that box behind; any other needs its space kept for it.
    if (p === 'absolute' || p === 'fixed') seat = b.parentElement;
    else { spacer = document.createElement('div'); spacer.style.cssText = 'height:0;margin:0;padding:0;border:0'; b.before(spacer); seat = spacer; }
    watch.observe(b);
  }
  document.addEventListener('playing', function (e) {
    var v = e.target;
    // Short silent loops are decoration.
    if (v.tagName === 'VIDEO' && big(v) && !v.loop && !advert(v) && !(v.duration < 8)) follow(v, function () { return !v.paused && !v.ended; });
  }, true);
  // Another site's player inside this page keeps its state to itself, but tapping it does move the focus there.
  addEventListener('blur', function () {
    setTimeout(function () { var f = document.activeElement; if (f && f.tagName === 'IFRAME' && players.test(f.src) && big(f)) { eager = false; follow(f, function () { return true; }); } }, 80);
  });
  window.__keepVideo = function () {
    if (box) return;
    var v = [].slice.call(document.querySelectorAll('article video, main video, [role=main] video')).filter(function (v) { return big(v) && !v.loop && !advert(v) && rect(v).top < innerHeight * 3; })[0];
    if (!v) return;
    eager = true;
    if (!v.paused) return follow(v, function () { return !v.paused && !v.ended; });
    v.muted = true;
    var p = v.play(); if (p && p.catch) p.catch(function () { eager = false; });
  };
  if (begin) window.__keepVideo();
})"""
