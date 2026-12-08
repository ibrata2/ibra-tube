package com.ibrata2.ibratube

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** YouTube inside the app: browse and watch, download the video you are on, and keep it playing (the sound) when you
 * leave the app or lock the phone. */
@SuppressLint("SetJavaScriptEnabled")
class YouTubePage(private val activity: Activity, private val onUrl: (String?) -> Unit) {
    val web = WebView(activity)
    private var fullscreen: View? = null
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null
    private var chrome: WebChromeClient? = null

    /** YouTube stops its video when the page is hidden: the page is told it is always visible. */
    private val keepPlaying = """
        (function () {
          try {
            Object.defineProperty(document, 'hidden', { configurable: true, get: function () { return false; } });
            Object.defineProperty(document, 'visibilityState', { configurable: true, get: function () { return 'visible'; } });
            Object.defineProperty(document, 'webkitHidden', { configurable: true, get: function () { return false; } });
            Object.defineProperty(document, 'webkitVisibilityState', { configurable: true, get: function () { return 'visible'; } });
          } catch (e) {}
          var stop = function (e) { e.stopImmediatePropagation(); };
          ['visibilitychange', 'webkitvisibilitychange'].forEach(function (n) { document.addEventListener(n, stop, true); window.addEventListener(n, stop, true); });
          window.addEventListener('pagehide', stop, true);
          window.addEventListener('blur', stop, true);
        })();
    """.trimIndent()

    /** The watch page on the wide car screen, like YouTube on a computer: the video big on the left,
     * the title, the channel and the next videos in a column on the right. YouTube changes pages without
     * reloading, so this checks every second. */
    private val watchLayout = """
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
    """.trimIndent()

    /** For the test tools: what the page is made of (logged). */
    fun dump() = web.evaluateJavascript("""
        (function(){var out=[];function w(e,d){if(d>9)return;var r=e.getBoundingClientRect();
        if(r.width>60&&r.height>20){out.push(Array(d+1).join(' ')+e.tagName.toLowerCase()+(e.id?'#'+e.id:'')+
        (typeof e.className=='string'&&e.className?'.'+e.className.trim().split(/\s+/).slice(0,3).join('.'):'')+
        ' ['+Math.round(r.left)+','+Math.round(r.top)+' '+Math.round(r.width)+'x'+Math.round(r.height)+'] '+getComputedStyle(e).position);}
        for(var i=0;i<e.children.length;i++)w(e.children[i],d+1);}
        w(document.body,0);out.unshift('W='+innerWidth+' H='+innerHeight+' url='+location.href+' cls='+document.documentElement.className);
        for(var i=0;i<out.length;i+=40)console.log('IBRAYT '+out.slice(i,i+40).join('
'));})()
    """.trimIndent(), null)

    init {
        web.setBackgroundColor(Color.BLACK)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, keepPlaying, setOf("*"))
            WebViewCompat.addDocumentStartJavaScript(web, watchLayout, setOf("https://m.youtube.com", "https://www.youtube.com"))
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                // YouTube pages stay here; app links (intent://, vnd.youtube://) are not opened
                return !(u.scheme == "http" || u.scheme == "https")
            }
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(keepPlaying, null)
                onUrl(url)
            }
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { onUrl(url) }
            override fun onPageFinished(view: WebView, url: String?) {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(watchLayout, null)
            }
        }
        chrome = object : WebChromeClient() {
            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.message().startsWith("IBRAYT")) android.util.Log.i("IBRAYT", m.message())
                return super.onConsoleMessage(m)
            }
            // the video's full-screen button
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                fullscreen = view; fullscreenDone = callback
                (activity.window.decorView as FrameLayout).addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                activity.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            override fun onHideCustomView() {
                fullscreen?.let { (activity.window.decorView as FrameLayout).removeView(it) }
                fullscreen = null
                fullscreenDone?.onCustomViewHidden()
                activity.window.decorView.systemUiVisibility = 0
            }
        }
        web.webChromeClient = chrome
        web.loadUrl(Prefs.youtubeHome)
    }

    fun home() = web.loadUrl(Prefs.youtubeHome)

    /** Back inside the site (or out of full screen); false when there is nowhere to go back to. */
    fun back(): Boolean {
        if (fullscreen != null) { chrome?.onHideCustomView(); return true }
        if (web.canGoBack()) { web.goBack(); return true }
        return false
    }

    /** Asks the page whether its video is playing. */
    fun isPlaying(result: (Boolean) -> Unit) =
        web.evaluateJavascript("(function(){var v=document.querySelector('video');return !!(v&&!v.paused);})()") { result(it == "true") }

    fun play() = web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v&&v.paused)v.play();})()", null)
    fun pause() = web.evaluateJavascript("(function(){var v=document.querySelector('video');if(v)v.pause();})()", null)

    companion object {
        /** The video page you are on (a watch page or a Short), as a link the downloader understands. */
        fun videoLink(url: String?): String? {
            val u = Uri.parse(url ?: return null)
            if (u.host?.endsWith("youtube.com") != true) return null
            val parts = u.pathSegments
            if (parts.firstOrNull() == "shorts" && parts.size > 1) return "https://www.youtube.com/watch?v=${parts[1]}"
            if (parts.firstOrNull() == "watch") u.getQueryParameter("v")?.let { return "https://www.youtube.com/watch?v=$it" }
            return null
        }
    }
}
