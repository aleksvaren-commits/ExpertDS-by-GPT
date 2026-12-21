package ru.expertds.player

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.CookieManager
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.util.Log
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

/**
 * Плеер Gecko Touch CMS: открывает страницу /player сервера на весь экран.
 * Настройки спрятаны: 5 быстрых нажатий в левом верхнем углу, затем PIN.
 */
class PlayerActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private var nativePlayer: ExoPlayer? = null
    private var nativePlayerView: PlayerView? = null
    private var nativeVideoUrl: String? = null
    private var settingsCorner: View? = null
    private val ui = Handler(Looper.getMainLooper())
    private var offline = false
    @Volatile private var cacheReportDeviceId: String? = null
    @Volatile private var cacheReportToken: String? = null
    @Volatile private var cacheReportFiles: List<Pair<String, Long>> = emptyList()
    private val cacheReportInFlight = AtomicBoolean(false)
    private val screenshotInFlight = AtomicBoolean(false)
    private val cacheReportRunnable = object : Runnable {
        override fun run() {
            sendCacheReport()
            ui.postDelayed(this, 30_000L)
        }
    }
    private var taps = 0
    private var firstTap = 0L
    private val retry = Runnable {
        offline = false
        loadPlayer()
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        setContentView(root)
        hideSystemUi()
        if (prefs.serverUrl.isEmpty()) showSetup() else startPlayer()
    }

    // ---------- Экран на весь размер ----------

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            val c = window.insetsController
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        // Кнопка «Назад» отключена: панель не должна случайно выходить из плеера
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        ui.removeCallbacks(cacheReportRunnable)
        stopNativeVideo(notifyPage = false)
        web?.destroy()
        web = null
        super.onDestroy()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    // ---------- Первая настройка ----------

    private fun normalizeUrl(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (!s.contains("://")) s = "http://$s"
        s = s.trimEnd('/')
        if (s.endsWith("/player")) s = s.removeSuffix("/player").trimEnd('/')
        val u = Uri.parse(s)
        if (u.host.isNullOrEmpty() || (u.scheme != "http" && u.scheme != "https")) return null
        return s
    }

    private fun showSetup() {
        root.removeAllViews()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(48), dp(24), dp(48), dp(24))

        fun label(t: String, size: Float, color: Int): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = size
            v.setTextColor(color)
            v.gravity = Gravity.CENTER
            return v
        }

        val title = label("Gecko Touch CMS", 30f, Color.parseColor("#60D812"))
        title.typeface = Typeface.DEFAULT_BOLD
        val hint = label(
            "Введите адрес сервера Gecko Touch CMS, например http://192.168.1.10:3000, и придумайте PIN для настроек панели",
            16f, Color.parseColor("#C5D2DD")
        )
        val url = EditText(this)
        url.hint = "Адрес сервера"
        url.setSingleLine()
        url.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        url.setTextColor(Color.WHITE)
        url.setHintTextColor(Color.GRAY)
        val pin = EditText(this)
        pin.hint = "PIN для настроек (4–8 цифр)"
        pin.setSingleLine()
        pin.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        pin.setTextColor(Color.WHITE)
        pin.setHintTextColor(Color.GRAY)
        val go = Button(this)
        go.text = "Подключить"
        go.setOnClickListener {
            val n = normalizeUrl(url.text.toString())
            val p = pin.text.toString().trim()
            when {
                n == null -> toast("Проверьте адрес сервера")
                p.length < 4 || p.length > 8 -> toast("PIN должен быть из 4–8 цифр")
                else -> {
                    prefs.serverUrl = n
                    prefs.pin = p
                    startPlayer()
                }
            }
        }
        val lp = LinearLayout.LayoutParams(dp(420), ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(14)
        box.addView(title)
        box.addView(hint, lp)
        box.addView(url, lp)
        box.addView(pin, lp)
        box.addView(go, lp)
        root.addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    // ---------- Плеер ----------

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun createWebView(): WebView {
        val w = WebView(this)
        w.setBackgroundColor(Color.BLACK)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.userAgentString = WebSettings.getDefaultUserAgent(this)
        s.setSupportZoom(false)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        s.builtInZoomControls = false
        s.displayZoomControls = false
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isLongClickable = false
        w.setOnLongClickListener { true }
        w.addJavascriptInterface(NativeVideoBridge(), "GeckoNativeVideo")
        w.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
                message?.let { Log.d("GeckoWeb", "${it.message()} (${it.sourceId()}:${it.lineNumber()})") }
                return true
            }
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                installNativeVideoBridge(view)
                CookieManager.getInstance().flush()
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                return uri.scheme != "http" && uri.scheme != "https"
            }
            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) showOffline()
            }

            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
                if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 500) showOffline()
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                // Страница упала: пересоздаём WebView
                ui.post { startPlayer() }
                return true
            }
        }
        return w
    }

    /**
     * CMS uses HTML5 <video> for uploaded video items. Route every such item
     * through Media3 so MP4 and MKV do not depend on WebView codec/container support.
     * Stream items are iframes and are deliberately left in WebView (e.g. RuTube).
     */
    private fun installNativeVideoBridge(view: WebView?) {
        val script = """
            (function() {
              if (window.__geckoNativeVideoPatch) return;
              window.__geckoNativeVideoPatch = true;
              window.__geckoNativeVideoElement = null;
              window.__geckoNativeVideoEnded = function(ok) {
                var v = window.__geckoNativeVideoElement;
                window.__geckoNativeVideoElement = null;
                if (!v) return;
                try { v.dispatchEvent(new Event(ok ? 'ended' : 'error')); } catch(e) {}
              };
              var originalPlay = HTMLMediaElement.prototype.play;
              HTMLMediaElement.prototype.play = function() {
                if (this.tagName === 'VIDEO') {
                  var u = this.currentSrc || this.src || this.getAttribute('src') || '';
                  if (u && /^https?:\/\//i.test(u)) {
                    window.__geckoNativeVideoElement = this;
                    try { GeckoNativeVideo.start(u, !!this.loop); }
                    catch(e) { window.__geckoNativeVideoEnded(false); }
                    return Promise.resolve();
                  }
                }
                return originalPlay.apply(this, arguments);
              };
              // Catch the first playlist item if it was created before this patch ran.
              document.querySelectorAll('video').forEach(function(v) {
                var u = v.currentSrc || v.src || v.getAttribute('src') || '';
                if (u && /^https?:\/\//i.test(u)) {
                  window.__geckoNativeVideoElement = v;
                  try { GeckoNativeVideo.start(u, !!v.loop); }
                  catch(e) { window.__geckoNativeVideoEnded(false); }
                }
              });
            })();
        """.trimIndent()
        view?.evaluateJavascript(script, null)
    }

    private inner class NativeVideoBridge {
        @JavascriptInterface
        fun reportConfig(filesJson: String, deviceId: String, token: String) {
            val parsed = try {
                val arr = JSONArray(filesJson)
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        if (!item.optString("type").equals("video", ignoreCase = true)) continue
                        val path = item.optString("url")
                        val size = item.optLong("size", 0L)
                        if (path.isNotBlank() && size > 0L) add(path to size)
                    }
                }
            } catch (e: Exception) {
                Log.w("GeckoCache", "Cannot parse CMS media manifest", e)
                emptyList()
            }
            val nextId = deviceId.takeIf { it.isNotBlank() }
            val nextToken = token.takeIf { it.isNotBlank() }
            val changed = nextId != cacheReportDeviceId || nextToken != cacheReportToken || parsed != cacheReportFiles
            cacheReportFiles = parsed
            cacheReportDeviceId = nextId
            cacheReportToken = nextToken
            if (changed) {
                ui.removeCallbacks(cacheReportRunnable)
                ui.post(cacheReportRunnable)
            }
        }

        @JavascriptInterface
        fun captureScreenshot(commandId: String) {
            if (commandId.isBlank()) return
            runOnUiThread { captureAndUploadScreenshot(commandId) }
        }

        @JavascriptInterface
        fun start(url: String, loop: Boolean) {
            runOnUiThread { startNativeVideo(url, loop) }
        }
    }

    /** Sends real native Media3 cache coverage for the current CMS video manifest. */
    private fun sendCacheReport() {
        val deviceId = cacheReportDeviceId ?: return
        val token = cacheReportToken ?: return
        if (!cacheReportInFlight.compareAndSet(false, true)) return
        val files = cacheReportFiles.toList()
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val cache = MediaCache.get(this).cache
                var have = 0
                var partialFiles = 0
                var cachedPlaylistBytes = 0L
                var manifestBytes = 0L
                for ((path, size) in files) {
                    manifestBytes += size
                    val absoluteUrl = if (path.startsWith("http://") || path.startsWith("https://")) {
                        path
                    } else {
                        prefs.serverUrl.trimEnd('/') + "/" + path.trimStart('/')
                    }
                    val key = Uri.parse(absoluteUrl).toString()
                    val spans = cache.getCachedSpans(key)
                    val bytes = spans.sumOf { it.length }.coerceAtMost(size)
                    cachedPlaylistBytes += bytes
                    if (bytes > 0L && bytes < size) partialFiles++
                    if (cache.isCached(key, 0L, size)) have++
                }
                val cacheJson = JSONObject().apply {
                    put("scope", "media3-video-stream-cache")
                    put("have", have)
                    put("total", files.size)
                    put("partialFiles", partialFiles)
                    put("cachedBytes", cachedPlaylistBytes)
                    put("manifestBytes", manifestBytes)
                    put("bytes", cache.cacheSpace)
                }
                val payload = JSONObject().apply {
                    put("app", versionName())
                    put("cache", cacheJson)
                }.toString().toByteArray(Charsets.UTF_8)
                val endpoint = prefs.serverUrl.trimEnd('/') + "/api/player/" +
                    java.net.URLEncoder.encode(deviceId, "UTF-8") + "?token=" +
                    java.net.URLEncoder.encode(token, "UTF-8")
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Cache-Control", "no-store")
                    setFixedLengthStreamingMode(payload.size)
                }
                connection.outputStream.use { it.write(payload) }
                val code = connection.responseCode
                if (code !in 200..299) Log.w("GeckoCache", "CMS cache report rejected: HTTP $code")
                else Log.d("GeckoCache", "Cache report sent: $have/${files.size}, ${cachedPlaylistBytes}/${manifestBytes} bytes")
            } catch (e: Exception) {
                Log.w("GeckoCache", "Cannot send cache report", e)
            } finally {
                connection?.disconnect()
                cacheReportInFlight.set(false)
            }
        }.start()
    }

    /** Captures the complete Android window, including the native Media3 SurfaceView, then uploads a JPEG. */
    private fun captureAndUploadScreenshot(commandId: String) {
        if (!screenshotInFlight.compareAndSet(false, true)) return
        val width = root.width
        val height = root.height
        if (width <= 0 || height <= 0) {
            screenshotInFlight.set(false)
            Log.w("GeckoScreenshot", "Cannot capture an empty display")
            return
        }
        try {
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            PixelCopy.request(window, source, { result ->
                if (result != PixelCopy.SUCCESS) {
                    source.recycle()
                    screenshotInFlight.set(false)
                    Log.w("GeckoScreenshot", "PixelCopy failed: $result")
                } else {
                    uploadScreenshotBitmap(source, commandId)
                }
            }, ui)
        } catch (e: Exception) {
            Log.e("GeckoScreenshot", "Cannot capture display", e)
            screenshotInFlight.set(false)
        }
    }

    private fun uploadScreenshotBitmap(source: Bitmap, commandId: String) {
        Thread {
            var connection: HttpURLConnection? = null
            var scaled: Bitmap? = null
            try {
                val maxEdge = maxOf(source.width, source.height)
                val scale = minOf(1f, 2560f / maxEdge.toFloat())
                val outWidth = (source.width * scale).toInt().coerceAtLeast(1)
                val outHeight = (source.height * scale).toInt().coerceAtLeast(1)
                val imageBitmap = if (scale < 1f) {
                    Bitmap.createScaledBitmap(source, outWidth, outHeight, true).also { scaled = it }
                } else source

                val stream = ByteArrayOutputStream()
                var quality = 78
                do {
                    stream.reset()
                    imageBitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
                    quality -= 8
                } while (stream.size() > 5_500_000 && quality >= 50)
                val image = stream.toByteArray()
                if (image.size > 6_000_000) throw IllegalStateException("Screenshot is larger than 6 MB")

                val deviceId = cacheReportDeviceId ?: throw IllegalStateException("Panel is not paired")
                val token = cacheReportToken ?: throw IllegalStateException("Panel token is unavailable")
                val endpoint = prefs.serverUrl.trimEnd('/') + "/api/player/" +
                    java.net.URLEncoder.encode(deviceId, "UTF-8") + "/screenshot?token=" +
                    java.net.URLEncoder.encode(token, "UTF-8") + "&command=" +
                    java.net.URLEncoder.encode(commandId, "UTF-8")
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    doOutput = true
                    setRequestProperty("Content-Type", "image/jpeg")
                    setRequestProperty("Cache-Control", "no-store")
                    setFixedLengthStreamingMode(image.size)
                }
                connection.outputStream.use { it.write(image) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val details = connection.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    throw IllegalStateException("CMS rejected screenshot: HTTP " + code + " " + details)
                }
                Log.i("GeckoScreenshot", "Screenshot uploaded: " + outWidth + "x" + outHeight + ", " + image.size + " bytes")
            } catch (e: Exception) {
                Log.e("GeckoScreenshot", "Cannot upload screenshot", e)
            } finally {
                connection?.disconnect()
                scaled?.recycle()
                source.recycle()
                screenshotInFlight.set(false)
            }
        }.start()
    }

    private fun startNativeVideo(url: String, loop: Boolean) {
        if (url.isBlank()) return
        if (nativeVideoUrl == url && nativePlayer != null) return
        stopNativeVideo(notifyPage = false)
        nativeVideoUrl = url
        try {
            val requestProperties = mutableMapOf<String, String>()
            val cookie = CookieManager.getInstance().getCookie(url)
            if (!cookie.isNullOrBlank()) requestProperties["Cookie"] = cookie
            // CMS-hosted uploaded media uses the persistent disk cache. External iframe streams stay in WebView.
            val dataSourceFactory = MediaCache.get(this).dataSourceFactory(
                WebSettings.getDefaultUserAgent(this), requestProperties
            )
            val player = ExoPlayer.Builder(this)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .build()
            val playerView = PlayerView(this).apply {
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                setShutterBackgroundColor(Color.BLACK)
                setBackgroundColor(Color.BLACK)
            }
            playerView.player = player
            nativePlayer = player
            nativePlayerView = playerView
            root.addView(playerView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            playerView.bringToFront()
            settingsCorner?.bringToFront()
            player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED && !loop) {
                        stopNativeVideo(notifyPage = true, success = true)
                    }
                }
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    Log.e("GeckoMedia3", "Native video playback failed: $url", error)
                    stopNativeVideo(notifyPage = true, success = false)
                }
            })
            player.setMediaItem(MediaItem.fromUri(url))
            player.prepare()
            player.playWhenReady = true
        } catch (e: Exception) {
            Log.e("GeckoMedia3", "Cannot start native video: $url", e)
            stopNativeVideo(notifyPage = true, success = false)
        }
    }

    private fun stopNativeVideo(notifyPage: Boolean, success: Boolean = false) {
        val urlWasPlaying = nativeVideoUrl
        nativePlayerView?.let { root.removeView(it) }
        nativePlayerView = null
        nativePlayer?.release()
        nativePlayer = null
        nativeVideoUrl = null
        if (notifyPage && urlWasPlaying != null) {
            web?.evaluateJavascript(
                "window.__geckoNativeVideoEnded && window.__geckoNativeVideoEnded(${success})", null
            )
        }
    }

    private fun startPlayer() {
        ui.removeCallbacks(retry)
        offline = false
        stopNativeVideo(notifyPage = false)
        web?.destroy()
        root.removeAllViews()
        settingsCorner = null
        val w = createWebView()
        web = w
        root.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Невидимый угол для входа в настройки
        val corner = View(this)
        corner.setOnClickListener { cornerTap() }
        settingsCorner = corner
        root.addView(corner, FrameLayout.LayoutParams(dp(140), dp(140), Gravity.TOP or Gravity.START))
        loadPlayer()
    }

    private fun loadPlayer() {
        // CMS открывается напрямую; видеопотоки не проходят через локальный прокси
        web?.loadUrl(prefs.serverUrl.trimEnd('/') + "/player")
    }

    private fun showOffline() {
        if (offline) return
        offline = true
        web?.loadUrl("file:///android_asset/offline.html")
        ui.postDelayed(retry, 5000)
    }

    // ---------- Скрытые настройки ----------

    private fun cornerTap() {
        val now = SystemClock.elapsedRealtime()
        if (now - firstTap > 4000) taps = 0
        if (taps == 0) firstTap = now
        taps++
        if (taps >= 5) {
            taps = 0
            askPin()
        }
    }

    private fun askPin() {
        if (prefs.pin.isEmpty()) {
            showSettings()
            return
        }
        val input = EditText(this)
        input.hint = "PIN"
        input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val holder = LinearLayout(this)
        holder.setPadding(dp(20), dp(8), dp(20), dp(8))
        holder.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AlertDialog.Builder(this)
            .setTitle("Настройки Gecko Touch CMS")
            .setView(holder)
            .setPositiveButton("Войти") { _, _ ->
                if (input.text.toString() == prefs.pin) showSettings() else toast("Неверный PIN")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    private fun showSettings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))

        fun label(t: String): TextView {
            val v = TextView(this)
            v.text = t
            v.textSize = 13f
            v.setPadding(0, dp(12), 0, dp(2))
            return v
        }

        val url = EditText(this)
        url.setText(prefs.serverUrl)
        url.setSingleLine()
        url.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        val pin = EditText(this)
        pin.hint = "Оставьте пустым, чтобы не менять"
        pin.setSingleLine()
        pin.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        val auto = CheckBox(this)
        auto.text = "Запускать при включении панели"
        auto.isChecked = prefs.autostart

        box.addView(label("Адрес сервера"))
        box.addView(url)
        box.addView(label("Новый PIN (4–8 цифр)"))
        box.addView(pin)
        box.addView(auto)
        box.addView(label("Версия приложения: " + versionName()))
        val cacheMb = MediaCache.get(this).cachedBytes() / (1024L * 1024L)
        box.addView(label("Состояние:\nПрямое подключение к серверу\nКеш видео: ${cacheMb} МБ / 8192 МБ"))

        AlertDialog.Builder(this)
            .setTitle("Настройки Gecko Touch CMS")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val n = normalizeUrl(url.text.toString())
                if (n == null) {
                    toast("Проверьте адрес сервера")
                } else {
                    val changed = n != prefs.serverUrl
                    prefs.serverUrl = n
                    val p = pin.text.toString().trim()
                    if (p.length in 4..8) prefs.pin = p
                    prefs.autostart = auto.isChecked
                    if (changed) {
                        // другой сервер: старый кеш и привязка не подходят
                        WebStorage.getInstance().deleteAllData()
                        web?.clearCache(true)
                        loadPlayer()
                    }
                }
            }
            .setNeutralButton("Ещё…") { _, _ -> showMore() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showMore() {
        val items = arrayOf(
            "Перезагрузить страницу",
            "Сбросить привязку панели (новый код)",
            "Очистить кеш страницы",
            "Очистить кеш видео",
            "Закрыть приложение"
        )
        AlertDialog.Builder(this)
            .setTitle("Ещё")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> loadPlayer()
                    1 -> {
                        WebStorage.getInstance().deleteAllData()
                        web?.clearCache(true)
                        loadPlayer()
                    }
                    2 -> {
                        loadPlayer()
                    }
                    3 -> {
                        try {
                            val cache = MediaCache.get(this).cache
                            cache.keys.toList().forEach { cache.removeResource(it) }
                            toast("Кеш видео очищен")
                        } catch (e: Exception) {
                            Log.e("GeckoCache", "Cannot clear cache", e)
                            toast("Не удалось очистить кеш")
                        }
                    }
                    4 -> finishAndRemoveTask()
                    else -> {}
                }
            }
            .setNegativeButton("Назад", null)
            .show()
    }
}
