(function () {
  if (window.__ibraWatch) return; window.__ibraWatch = 1;
  var css = "html.ibra-watch #player-container-id{position:fixed!important;left:0!important;top:var(--ibra-top,48px)!important;" +
    "width:var(--ibra-w,64vw)!important;height:calc(100vh - var(--ibra-top,48px))!important;max-height:none!important;min-height:0!important;" +
    "z-index:4!important;background:#000!important;margin:0!important;padding:0!important;transform:none!important}" +
    "html.ibra-watch #player-container-id #player,html.ibra-watch #player-container-id .player-container-inner," +
    "html.ibra-watch #player-container-id .html5-video-player,html.ibra-watch #movie_player,html.ibra-watch #player-container-id .html5-video-container" +
    "{width:100%!important;height:100%!important;max-height:none!important;padding:0!important;margin:0!important;position:relative!important;top:0!important;left:0!important}" +
    "html.ibra-watch #player-container-id video{width:100%!important;height:100%!important;left:0!important;top:0!important;object-fit:contain!important}" +
    "html.ibra-watch .player-size,html.ibra-watch .player-placeholder{display:none!important;height:0!important}" +
    "html.ibra-watch #app,html.ibra-watch ytm-app{padding-left:var(--ibra-w,64vw)!important;box-sizing:border-box!important}" +
    "html.ibra-watch ytm-watch,html.ibra-watch .watch-below-the-player,html.ibra-watch ytm-single-column-watch-next-results-renderer" +
    "{width:auto!important;max-width:none!important;margin:0!important;float:none!important}";
  function apply() {
    var d = document.documentElement;
    var on = /^\/watch/.test(location.pathname) && innerWidth > innerHeight * 1.2;
    if (!on) { d.classList.remove('ibra-watch'); return; }
    if (!document.getElementById('ibra-watch-css') && document.head) {
      var s = document.createElement('style'); s.id = 'ibra-watch-css'; s.textContent = css; document.head.appendChild(s);
    }
    var h = document.querySelector('ytm-mobile-topbar-renderer, #header-bar, header');
    var top = h ? Math.max(0, Math.round(h.getBoundingClientRect().bottom)) : 48;
    d.style.setProperty('--ibra-top', top + 'px');
    d.classList.add('ibra-watch');
  }
  setInterval(apply, 800); document.addEventListener('DOMContentLoaded', apply); apply();
})();
