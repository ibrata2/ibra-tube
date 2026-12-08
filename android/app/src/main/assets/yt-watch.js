// IBRA TUBE: YouTube's watch page on the wide car screen, like YouTube on a computer — the whole video on the left,
// the next videos in a wide column on the right (in Arabic too). YouTube changes pages without reloading: checked every second.
(function () {
  if (window.__ibraWatch) return; window.__ibraWatch = 1;
  var css =
    "html.ibra-watch .page-container{direction:ltr!important}" +
    "html.ibra-watch ytm-watch{width:var(--ibra-w)!important;max-width:var(--ibra-w)!important;margin:0!important;left:0!important;right:auto!important;direction:var(--ibra-dir)!important}" +
    "html.ibra-watch ytm-watch .player-size,html.ibra-watch ytm-watch .player-placeholder{width:var(--ibra-w)!important;max-width:var(--ibra-w)!important;height:var(--ibra-ph)!important;min-height:0!important;padding:0!important}" +
    "html.ibra-watch #player-container-id,html.ibra-watch .player-container{width:var(--ibra-w)!important;max-width:var(--ibra-w)!important;height:var(--ibra-ph)!important;max-height:var(--ibra-ph)!important;left:0!important;right:auto!important}" +
    "html.ibra-watch #player-container-id #player,html.ibra-watch #player-container-id .html5-video-player,html.ibra-watch #movie_player,html.ibra-watch .player-container-inner{width:100%!important;height:100%!important;max-height:none!important}" +
    "html.ibra-watch #player-container-id .html5-video-container{width:100%!important;height:100%!important}" +
    "html.ibra-watch #player-container-id video{width:100%!important;height:100%!important;left:0!important;top:0!important;object-fit:contain!important}" +
    "html.ibra-watch .related-items-container{left:var(--ibra-w)!important;right:auto!important;width:calc(100vw - var(--ibra-w))!important;direction:var(--ibra-dir)!important;padding:0 8px!important;box-sizing:border-box!important}" +
    "html.ibra-watch .related-items-container ytm-item-section-renderer,html.ibra-watch .related-items-container lazy-list{width:auto!important;max-width:none!important;margin:0!important}";
  var dir = '';
  function apply() {
    var d = document.documentElement;
    var on = /^\/watch/.test(location.pathname) && innerWidth > innerHeight * 1.2 && innerWidth >= 700;
    if (!on) { d.classList.remove('ibra-watch'); return; }
    if (!dir) dir = getComputedStyle(d).direction || 'ltr';
    if (!document.getElementById('ibra-watch-css') && document.head) {
      var s = document.createElement('style'); s.id = 'ibra-watch-css'; s.textContent = css; document.head.appendChild(s);
    }
    var h = document.querySelector('ytm-mobile-topbar-renderer');
    var top = h ? Math.max(0, Math.round(h.getBoundingClientRect().bottom)) : 48;
    var w = Math.round(innerWidth * 0.62);
    var ph = Math.min(Math.round(w * 9 / 16), innerHeight - top);
    d.style.setProperty('--ibra-w', w + 'px');
    d.style.setProperty('--ibra-ph', ph + 'px');
    d.style.setProperty('--ibra-dir', dir);
    d.classList.add('ibra-watch');
  }
  setInterval(apply, 800); document.addEventListener('DOMContentLoaded', apply); apply();
})();
