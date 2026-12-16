package ru.expertds.player

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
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
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Плеер Gecko Touch CMS: открывает страницу /player сервера на весь экран.
 * Настройки спрятаны: 5 быстрых нажатий в левом верхнем углу, затем PIN.
 */
class PlayerActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private val ui = Handler(Looper.getMainLooper())
    private var offline = false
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
        s.setSupportZoom(false)
        s.builtInZoomControls = false
        s.displayZoomControls = false
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isLongClickable = false
        w.setOnLongClickListener { true }
        w.webChromeClient = WebChromeClient()
        w.webViewClient = object : WebViewClient() {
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

    private fun startPlayer() {
        ui.removeCallbacks(retry)
        offline = false
        web?.destroy()
        root.removeAllViews()
        val w = createWebView()
        web = w
        root.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Невидимый угол для входа в настройки
        val corner = View(this)
        corner.setOnClickListener { cornerTap() }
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
        box.addView(label("Состояние:\n" + "Прямое подключение к серверу"))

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
                    3 -> finishAndRemoveTask()
                    else -> {}
                }
            }
            .setNegativeButton("Назад", null)
            .show()
    }
}
