package com.rt.galeriebrowser

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.util.Base64
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.GeolocationPermissions
import android.webkit.HttpAuthHandler
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class Tab(val isPrivate: Boolean) {
    lateinit var webView: WebView
    var title: String = "Nouvel onglet"
    var url: String = ""
    var progress: Int = 100
    var loading: Boolean = false
    var desktop: Boolean = false
    var pendingUrl: String? = null
}

private const val ERROR_TITLE = "Page inaccessible"
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

internal enum class Kind { PHOTO, LIVE_MEDIA, OTHER }

internal class BlobReq(val name: String, val isPrivate: Boolean)

class MainActivity : ComponentActivity() {

    private lateinit var prefs: Prefs
    private lateinit var store: Store
    private lateinit var defaultUa: String

    private val tabs = mutableListOf<Tab>()
    private var current: Tab? = null

    private lateinit var root: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var urlField: EditText
    private lateinit var lockView: TextView
    private lateinit var reloadBtn: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var tabsBtn: TextView
    private lateinit var backBtn: TextView
    private lateinit var fwdBtn: TextView

    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null

    // ---- Sélection de fichiers ----
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val fileLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val cb = fileCallback
            fileCallback = null
            if (cb != null) {
                val uris = WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)
                cb.onReceiveValue(uris)
            }
        }

    // ---- Autorisations Android ----
    private var permCallback: ((Boolean) -> Unit)? = null
    private var permRequireAll = true
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val cb = permCallback
            permCallback = null
            if (cb != null) {
                val ok = if (permRequireAll) result.values.all { it } else result.values.any { it }
                cb(ok)
            }
        }

    // ---- Favoris / historique / téléchargements ----
    private val itemsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val u = res.data?.getStringExtra("url")
            if (u != null) {
                val t = current
                if (t != null) t.webView.loadUrl(u)
            }
        }

    private val blobRequests = ConcurrentHashMap<String, BlobReq>()

    // =====================================================================
    // Cycle de vie
    // =====================================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        store = Store(this)
        defaultUa = cleanUserAgent(WebSettings.getDefaultUserAgent(this))
        CookieManager.getInstance().setAcceptCookie(prefs.acceptCookies)
        buildUi()
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { handleBack() }
        startTabs(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val u = viewUrlFrom(intent)
        if (u != null) newTab(u)
    }

    override fun onResume() {
        super.onResume()
        applyPrefsToTabs()
        current?.webView?.onResume()
    }

    override fun onPause() {
        saveTabs()
        current?.webView?.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        val hadPrivate = tabs.any { it.isPrivate }
        for (t in tabs) destroyWebView(t.webView)
        tabs.clear()
        if (hadPrivate && prefs.clearPrivateOnClose) Data.clearSiteData(this)
        super.onDestroy()
    }

    private fun handleBack() {
        if (customView != null) {
            hideCustomView()
            return
        }
        val t = current
        if (t != null && t.webView.canGoBack()) {
            t.webView.goBack()
        } else if (t != null && tabs.size > 1) {
            closeTab(t)
        } else {
            finish()
        }
    }

    // =====================================================================
    // Interface
    // =====================================================================

    private fun iconButton(label: String, desc: String, onClick: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 22f
        tv.gravity = Gravity.CENTER
        tv.setTextColor(0xFF3C4043.toInt())
        tv.contentDescription = desc
        val out = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)
        tv.setBackgroundResource(out.resourceId)
        tv.setOnClickListener { onClick() }
        return tv
    }

    private fun buildUi() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)

        // Barre du haut : [champ adresse] [recharger] [menu]
        topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(dp(8), dp(4), dp(4), dp(4))
        topBar.setBackgroundColor(Color.WHITE)

        val field = LinearLayout(this)
        field.orientation = LinearLayout.HORIZONTAL
        field.gravity = Gravity.CENTER_VERTICAL
        val fieldBg = GradientDrawable()
        fieldBg.cornerRadius = dp(22).toFloat()
        fieldBg.setColor(0xFFF1F3F4.toInt())
        field.background = fieldBg
        field.setPadding(dp(12), 0, dp(8), 0)

        lockView = TextView(this)
        lockView.text = "🔍"
        lockView.textSize = 14f
        lockView.setPadding(0, 0, dp(8), 0)
        field.addView(lockView)

        urlField = EditText(this)
        urlField.background = null
        urlField.textSize = 15f
        urlField.setSingleLine(true)
        urlField.hint = "Rechercher ou saisir une adresse"
        urlField.setTextColor(0xFF202124.toInt())
        urlField.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        urlField.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        urlField.setSelectAllOnFocus(true)
        urlField.setPadding(0, dp(10), 0, dp(10))
        urlField.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                goFromField()
                true
            } else {
                false
            }
        }
        urlField.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) updateUi() }
        field.addView(urlField, LinearLayout.LayoutParams(0, WRAP, 1f))
        topBar.addView(field, LinearLayout.LayoutParams(0, dp(44), 1f))

        reloadBtn = iconButton("↻", "Actualiser") { reloadOrStop() }
        topBar.addView(reloadBtn, LinearLayout.LayoutParams(dp(44), dp(44)))
        val menuBtn = iconButton("⋮", "Menu") { }
        menuBtn.setOnClickListener { showMenu(menuBtn) }
        topBar.addView(menuBtn, LinearLayout.LayoutParams(dp(40), dp(44)))
        root.addView(topBar)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progressBar.max = 100
        progressBar.visibility = View.GONE
        progressBar.progressTintList = ColorStateList.valueOf(0xFF1A73E8.toInt())
        root.addView(progressBar, LinearLayout.LayoutParams(MATCH, dp(3)))

        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val divider = View(this)
        divider.setBackgroundColor(0xFFDADCE0.toInt())
        root.addView(divider, LinearLayout.LayoutParams(MATCH, dp(1)))

        // Barre du bas : retour, avancer, accueil, favoris, onglets
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER_VERTICAL
        bottom.setBackgroundColor(Color.WHITE)

        backBtn = iconButton("←", "Retour") { current?.let { if (it.webView.canGoBack()) it.webView.goBack() } }
        fwdBtn = iconButton("→", "Avancer") { current?.let { if (it.webView.canGoForward()) it.webView.goForward() } }
        val homeBtn = iconButton("⌂", "Accueil") { current?.let { loadHome(it) } }
        val favBtn = iconButton("★", "Favoris") { openItems("bookmarks") }

        tabsBtn = TextView(this)
        tabsBtn.gravity = Gravity.CENTER
        tabsBtn.textSize = 13f
        tabsBtn.setTypeface(Typeface.DEFAULT_BOLD)
        tabsBtn.setTextColor(0xFF3C4043.toInt())
        val tabsBg = GradientDrawable()
        tabsBg.setStroke(dp(2), 0xFF3C4043.toInt())
        tabsBg.cornerRadius = dp(5).toFloat()
        tabsBtn.background = tabsBg
        val tabsWrap = FrameLayout(this)
        tabsWrap.contentDescription = "Onglets"
        tabsWrap.addView(tabsBtn, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        tabsWrap.setOnClickListener { showTabs() }

        bottom.addView(backBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottom.addView(fwdBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottom.addView(homeBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottom.addView(favBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
        bottom.addView(tabsWrap, LinearLayout.LayoutParams(0, dp(48), 1f))
        root.addView(bottom, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun displayUrl(url: String): String {
        if (url.isEmpty() || url == HOME || url.startsWith("data:")) return ""
        return url.removePrefix("https://")
    }

    private fun updateUi() {
        val t = current ?: return
        if (!urlField.hasFocus()) urlField.setText(displayUrl(t.url))
        lockView.text = when {
            t.url.startsWith("https://") -> "🔒"
            t.url.startsWith("http://") -> "⚠"
            else -> "🔍"
        }
        reloadBtn.text = if (t.loading) "✕" else "↻"
        if (t.loading && t.progress < 100) {
            progressBar.visibility = View.VISIBLE
            progressBar.progress = t.progress
        } else {
            progressBar.visibility = View.GONE
        }
        tabsBtn.text = tabs.size.toString()
        backBtn.alpha = if (t.webView.canGoBack()) 1f else 0.35f
        fwdBtn.alpha = if (t.webView.canGoForward()) 1f else 0.35f
        topBar.setBackgroundColor(if (t.isPrivate) 0xFFDADCE0.toInt() else Color.WHITE)
        if (t.isPrivate) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(urlField.windowToken, 0)
    }

    private fun goFromField() {
        val u = Url.fromInput(urlField.text.toString(), prefs.engine)
        if (u.isEmpty()) return
        hideKeyboard()
        urlField.clearFocus()
        current?.webView?.loadUrl(u)
    }

    private fun reloadOrStop() {
        val t = current ?: return
        if (t.loading) {
            t.webView.stopLoading()
            t.loading = false
            t.progress = 100
            updateUi()
        } else {
            t.webView.reload()
        }
    }

    // =====================================================================
    // Onglets
    // =====================================================================

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createWebView(tab: Tab): WebView {
        val wv = WebView(this)
        wv.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
        val s = wv.settings
        s.javaScriptEnabled = prefs.javascript
        s.domStorageEnabled = true
        s.databaseEnabled = !tab.isPrivate
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.mediaPlaybackRequiresUserGesture = true
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.setSupportZoom(true)
        s.useWideViewPort = true
        s.loadWithOverviewMode = tab.desktop
        s.cacheMode = if (tab.isPrivate) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        s.setSafeBrowsingEnabled(prefs.safeBrowsing)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.userAgentString = if (tab.desktop) DESKTOP_UA else defaultUa

        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, prefs.thirdPartyCookies)
        wv.webViewClient = Client(tab)
        wv.webChromeClient = Chrome(tab)
        wv.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(wv, url, userAgent, contentDisposition, mimeType, tab.isPrivate)
        })
        wv.addJavascriptInterface(Bridge(), "GalerieBridge")
        return wv
    }

    private fun addTab(isPrivate: Boolean): Tab {
        val tab = Tab(isPrivate)
        tab.webView = createWebView(tab)
        tabs.add(tab)
        return tab
    }

    private fun newTab(url: String?, isPrivate: Boolean = prefs.privateByDefault): Tab {
        val tab = addTab(isPrivate)
        selectTab(tab)
        if (url != null) load(tab, url) else loadHome(tab)
        return tab
    }

    private fun load(tab: Tab, url: String) {
        if (url.isEmpty() || url == HOME) loadHome(tab) else tab.webView.loadUrl(url)
    }

    private fun loadHome(tab: Tab) {
        val hp = prefs.homepage.trim()
        if (hp.isNotEmpty()) {
            tab.webView.loadUrl(Url.fromInput(hp, prefs.engine))
            return
        }
        val html = HomePage.html(store.bookmarks(), Url.engineAt(prefs.engine))
        tab.webView.loadDataWithBaseURL(HOME, html, "text/html", "utf-8", HOME)
    }

    private fun selectTab(tab: Tab) {
        val old = current
        if (old != null && old !== tab) old.webView.onPause()
        current = tab
        content.removeAllViews()
        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
        content.addView(tab.webView, FrameLayout.LayoutParams(MATCH, MATCH))
        tab.webView.onResume()
        tab.webView.requestFocus()
        val p = tab.pendingUrl
        if (p != null) {
            tab.pendingUrl = null
            load(tab, p)
        }
        updateUi()
    }

    private fun destroyWebView(wv: WebView) {
        try {
            wv.stopLoading()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        } catch (e: Exception) {
            // ignoré
        }
    }

    private fun closeTab(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        tabs.removeAt(idx)
        val wasCurrent = tab === current
        if (wasCurrent) {
            current = null
            content.removeAllViews()
        }
        destroyWebView(tab.webView)
        if (tab.isPrivate && tabs.none { it.isPrivate } && prefs.clearPrivateOnClose) {
            Data.clearSiteData(this)
        }
        if (tabs.isEmpty()) {
            newTab(null)
            return
        }
        if (wasCurrent) selectTab(tabs[minOf(idx, tabs.size - 1)]) else updateUi()
    }

    private fun replaceWebView(tab: Tab) {
        val url = tab.url
        val wasCurrent = tab === current
        destroyWebView(tab.webView)
        tab.webView = createWebView(tab)
        tab.loading = false
        if (wasCurrent) {
            current = null
            selectTab(tab)
        }
        if (url.startsWith("http")) tab.webView.loadUrl(url) else loadHome(tab)
    }

    private fun showTabs() {
        val list = ListView(this)
        var dialog: AlertDialog? = null
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = tabs.size
            override fun getItem(position: Int): Any = tabs[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val tab = tabs[position]
                val row = LinearLayout(this@MainActivity)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(dp(16), 0, dp(4), 0)
                val tv = TextView(this@MainActivity)
                val name = (if (tab.isPrivate) "🕶 " else "") + tab.title.ifBlank { displayUrl(tab.url) }
                tv.text = name
                tv.textSize = 15f
                tv.maxLines = 1
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.setTextColor(0xFF202124.toInt())
                if (tab === current) tv.setTypeface(Typeface.DEFAULT_BOLD)
                row.addView(tv, LinearLayout.LayoutParams(0, dp(52), 1f))
                val close = TextView(this@MainActivity)
                close.text = "✕"
                close.textSize = 18f
                close.gravity = Gravity.CENTER
                close.contentDescription = "Fermer l'onglet"
                close.setOnClickListener {
                    closeTab(tab)
                    notifyDataSetChanged()
                }
                row.addView(close, LinearLayout.LayoutParams(dp(48), dp(52)))
                return row
            }
        }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            selectTab(tabs[position])
            dialog?.dismiss()
        }
        dialog = AlertDialog.Builder(this)
            .setTitle("Onglets (" + tabs.size + ")")
            .setView(list)
            .setPositiveButton("Nouvel onglet") { _, _ -> newTab(null) }
            .setNeutralButton("Onglet privé") { _, _ -> newTab(null, true) }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun saveTabs() {
        val arr = JSONArray()
        var cur = 0
        var n = 0
        for (t in tabs) {
            if (t.isPrivate) continue
            if (t === current) cur = n
            val u = t.pendingUrl ?: t.url
            arr.put(if (u == HOME || u.startsWith("data:")) "" else u)
            n++
        }
        val o = JSONObject()
        o.put("tabs", arr)
        o.put("cur", cur)
        prefs.tabsJson = o.toString()
    }

    private fun restoreTabs(): Boolean {
        val raw = prefs.tabsJson
        if (raw.isEmpty()) return false
        try {
            val o = JSONObject(raw)
            val arr = o.getJSONArray("tabs")
            val cur = o.optInt("cur", 0)
            val max = minOf(arr.length(), 20)
            for (i in 0 until max) {
                val u = arr.getString(i)
                val tab = addTab(false)
                tab.pendingUrl = if (u.isEmpty()) HOME else u
                tab.url = u
                tab.title = if (u.isEmpty()) "Accueil" else (Uri.parse(u).host ?: u)
            }
            if (tabs.isEmpty()) return false
            selectTab(tabs[cur.coerceIn(0, tabs.size - 1)])
            return true
        } catch (e: Exception) {
            return false
        }
    }

    private fun viewUrlFrom(intent: Intent?): String? {
        val i = intent ?: return null
        if (i.action != Intent.ACTION_VIEW) return null
        val d = i.data ?: return null
        val scheme = d.scheme
        return if (scheme == "http" || scheme == "https") d.toString() else null
    }

    private fun startTabs(intent: Intent?) {
        val viewUrl = viewUrlFrom(intent)
        var restored = false
        if (prefs.restoreTabs) restored = restoreTabs()
        if (viewUrl != null) {
            newTab(viewUrl)
        } else if (!restored) {
            newTab(null)
        }
    }

    private fun applyPrefsToTabs() {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(prefs.acceptCookies)
        for (t in tabs) {
            val s = t.webView.settings
            s.javaScriptEnabled = prefs.javascript
            s.setSafeBrowsingEnabled(prefs.safeBrowsing)
            cm.setAcceptThirdPartyCookies(t.webView, prefs.thirdPartyCookies)
        }
    }

    // =====================================================================
    // Menu
    // =====================================================================

    private fun showMenu(anchor: View) {
        val t = current ?: return
        val pm = PopupMenu(this, anchor)
        val m = pm.menu
        m.add(0, 1, 0, "Nouvel onglet")
        m.add(0, 2, 0, "Nouvel onglet privé")
        val isWeb = t.url.startsWith("http://") || t.url.startsWith("https://")
        val bookmarked = isWeb && store.isBookmarked(t.url)
        m.add(0, 3, 0, if (bookmarked) "Retirer des favoris" else "Ajouter aux favoris")
        m.add(0, 4, 0, "Favoris")
        m.add(0, 5, 0, "Historique")
        m.add(0, 6, 0, "Téléchargements")
        val desk = m.add(0, 7, 0, "Version ordinateur")
        desk.isCheckable = true
        desk.isChecked = t.desktop
        m.add(0, 8, 0, "Partager la page")
        m.add(0, 9, 0, "Tester caméra → galerie")
        m.add(0, 10, 0, "Paramètres")
        pm.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> newTab(null)
                2 -> newTab(null, true)
                3 -> {
                    if (!isWeb) {
                        toast("Ouvrez d'abord un site")
                    } else if (bookmarked) {
                        store.removeBookmark(t.url)
                        toast("Favori retiré")
                    } else {
                        store.addBookmark(t.title, t.url)
                        toast("Ajouté aux favoris")
                    }
                }
                4 -> openItems("bookmarks")
                5 -> openItems("history")
                6 -> openItems("downloads")
                7 -> toggleDesktop(t)
                8 -> {
                    if (isWeb) {
                        val send = Intent(Intent.ACTION_SEND)
                        send.type = "text/plain"
                        send.putExtra(Intent.EXTRA_TEXT, t.url)
                        startActivity(Intent.createChooser(send, "Partager"))
                    } else {
                        toast("Rien à partager")
                    }
                }
                9 -> openTestPage()
                10 -> startActivity(Intent(this, SettingsActivity::class.java))
            }
            true
        }
        pm.show()
    }

    private fun openItems(mode: String) {
        val i = Intent(this, ItemsActivity::class.java)
        i.putExtra("mode", mode)
        itemsLauncher.launch(i)
    }

    private fun toggleDesktop(t: Tab) {
        t.desktop = !t.desktop
        val s = t.webView.settings
        s.userAgentString = if (t.desktop) DESKTOP_UA else defaultUa
        s.useWideViewPort = true
        s.loadWithOverviewMode = t.desktop
        t.webView.reload()
    }

    private fun openTestPage() {
        val t = current ?: return
        if (!prefs.javascript) {
            toast("Activez JavaScript dans les paramètres pour la page de test")
            return
        }
        try {
            val html = assets.open("test.html").bufferedReader().use { it.readText() }
            t.webView.loadDataWithBaseURL("https://galerie.test/", html, "text/html", "utf-8", "https://galerie.test/")
        } catch (e: Exception) {
            toast("Page de test introuvable")
        }
    }

    // =====================================================================
    // Autorisations
    // =====================================================================

    private fun ensurePerms(perms: List<String>, requireAll: Boolean, cb: (Boolean) -> Unit) {
        val missing = perms.distinct().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            cb(true)
            return
        }
        permCallback?.invoke(false)
        permCallback = cb
        permRequireAll = requireAll
        permLauncher.launch(missing.toTypedArray())
    }

    private fun handleWebPermission(request: PermissionRequest) {
        val host = request.origin.host ?: request.origin.toString()
        val granted = mutableListOf<String>()
        val androidPerms = mutableListOf<String>()
        val wants = mutableListOf<String>()
        for (r in request.resources) {
            if (r == PermissionRequest.RESOURCE_VIDEO_CAPTURE && prefs.allowLiveCamera) {
                granted.add(r)
                androidPerms.add(Manifest.permission.CAMERA)
                wants.add("la caméra")
            } else if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE && prefs.allowMic) {
                granted.add(r)
                androidPerms.add(Manifest.permission.RECORD_AUDIO)
                wants.add("le microphone")
            } else if (r == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID) {
                granted.add(r)
            }
        }
        if (granted.isEmpty()) {
            request.deny()
            return
        }
        if (wants.isEmpty()) {
            request.grant(granted.toTypedArray())
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Autorisation")
            .setMessage(host + " souhaite utiliser " + wants.joinToString(" et ") + ".")
            .setPositiveButton("Autoriser") { _, _ ->
                ensurePerms(androidPerms, true) { ok ->
                    if (ok) request.grant(granted.toTypedArray()) else request.deny()
                }
            }
            .setNegativeButton("Refuser") { _, _ -> request.deny() }
            .setOnCancelListener { request.deny() }
            .show()
    }

    // =====================================================================
    // CAMÉRA → GALERIE
    // =====================================================================

    private fun classify(accept: List<String>, capture: Boolean): Kind {
        if (accept.isEmpty()) return if (capture) Kind.PHOTO else Kind.OTHER
        val imageExt = setOf(".jpg", ".jpeg", ".png", ".gif", ".webp", ".heic", ".heif", ".bmp", ".avif")
        if (accept.all { it.startsWith("image/") || it in imageExt }) return Kind.PHOTO
        if (accept.all { it.startsWith("video/") || it.startsWith("audio/") }) return Kind.LIVE_MEDIA
        return Kind.OTHER
    }

    private fun buildGalleryIntent(accept: List<String>, multiple: Boolean): Intent {
        val mimes = accept
            .mapNotNull { a ->
                if (a.startsWith(".")) MimeTypeMap.getSingleton().getMimeTypeFromExtension(a.removePrefix(".")) else a
            }
            .distinct()
            .ifEmpty { listOf("image/*") }
        val mode = prefs.pickerMode
        if (mode == 2 && Build.VERSION.SDK_INT >= 33) {
            val i = Intent(MediaStore.ACTION_PICK_IMAGES)
            if (multiple) i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
            if (mimes.size == 1 && mimes[0] != "image/*") i.type = mimes[0]
            return i
        }
        val i = Intent(if (mode == 1) Intent.ACTION_GET_CONTENT else Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        if (mimes.size == 1) {
            i.type = mimes[0]
        } else {
            i.type = "*/*"
            i.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
        }
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return i
    }

    private fun launchPicker(intent: Intent, cb: ValueCallback<Array<Uri>>) {
        fileCallback?.onReceiveValue(null)
        fileCallback = cb
        try {
            fileLauncher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                val alt = Intent(Intent.ACTION_GET_CONTENT)
                alt.addCategory(Intent.CATEGORY_OPENABLE)
                alt.type = "image/*"
                alt.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
                fileLauncher.launch(alt)
            } catch (e2: Exception) {
                fileCallback = null
                cb.onReceiveValue(null)
            }
        } catch (e: Exception) {
            fileCallback = null
            cb.onReceiveValue(null)
        }
    }

    /**
     * Appelé par le moteur Web pour chaque champ <input type="file">.
     * @return true si l'application prend en charge la sélection, false pour le comportement normal.
     */
    private fun handleFileChooser(
        callback: ValueCallback<Array<Uri>>,
        params: WebChromeClient.FileChooserParams
    ): Boolean {
        // Paramètre désactivé : comportement normal (caméra possible).
        if (!prefs.replaceCamera) return false

        val accept = (params.acceptTypes ?: emptyArray())
            .flatMap { it.split(",") }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val kind = classify(accept, params.isCaptureEnabled)
        val multiple = params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE

        return when (kind) {
            // Vidéo / audio : on ne touche à rien.
            Kind.LIVE_MEDIA -> false
            // Photo (avec ou sans "capture") : on ouvre la galerie, jamais l'appareil photo.
            Kind.PHOTO -> {
                launchPicker(buildGalleryIntent(accept, multiple), callback)
                true
            }
            // Autres fichiers : sélecteur standard.
            Kind.OTHER -> {
                launchPicker(params.createIntent(), callback)
                true
            }
        }
    }

    // =====================================================================
    // Téléchargements
    // =====================================================================

    private fun withStoragePermission(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 29) {
            action()
            return
        }
        ensurePerms(listOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), true) { ok ->
            if (ok) action() else toast("Autorisation de stockage refusée")
        }
    }

    private fun startDownload(
        wv: WebView, url: String, userAgent: String?, contentDisposition: String?,
        mime: String?, isPrivate: Boolean
    ) {
        if (url.startsWith("blob:")) {
            withStoragePermission { requestBlob(wv, url, contentDisposition, mime, isPrivate) }
            return
        }
        if (url.startsWith("data:")) {
            withStoragePermission { saveDataUrl(url, isPrivate) }
            return
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("Téléchargement non pris en charge")
            return
        }
        withStoragePermission {
            try {
                val name = URLUtil.guessFileName(url, contentDisposition, mime)
                val req = DownloadManager.Request(Uri.parse(url))
                if (!mime.isNullOrEmpty()) req.setMimeType(mime)
                val cookie = CookieManager.getInstance().getCookie(url)
                if (!cookie.isNullOrEmpty()) req.addRequestHeader("Cookie", cookie)
                if (!userAgent.isNullOrEmpty()) req.addRequestHeader("User-Agent", userAgent)
                val ref = wv.url
                if (!ref.isNullOrEmpty() && ref.startsWith("http")) req.addRequestHeader("Referer", ref)
                req.setTitle(name)
                req.setDescription(Uri.parse(url).host ?: "")
                req.setNotificationVisibility(
                    if (prefs.downloadNotifications) DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    else DownloadManager.Request.VISIBILITY_VISIBLE
                )
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                val dm = getSystemService(DownloadManager::class.java)
                val id = dm.enqueue(req)
                if (!isPrivate) store.addDownload(name, url, "dm:$id")
                toast("Téléchargement démarré : $name")
            } catch (e: Exception) {
                toast("Impossible de lancer le téléchargement")
            }
        }
    }

    private fun requestBlob(wv: WebView, url: String, cd: String?, mime: String?, isPrivate: Boolean) {
        val name = URLUtil.guessFileName(url, cd, mime)
        val token = UUID.randomUUID().toString()
        blobRequests[token] = BlobReq(name, isPrivate)
        val js = "(function(){var t=" + JSONObject.quote(token) +
            ";fetch(" + JSONObject.quote(url) + ")" +
            ".then(function(r){return r.blob();})" +
            ".then(function(b){var f=new FileReader();" +
            "f.onloadend=function(){GalerieBridge.saveBlob(t,String(f.result),b.type||'');};" +
            "f.readAsDataURL(b);})" +
            ".catch(function(e){GalerieBridge.fail(t,String(e));});})();"
        wv.evaluateJavascript(js, null)
    }

    private fun saveDataUrl(url: String, isPrivate: Boolean) {
        try {
            val header = url.substringBefore(",").removePrefix("data:")
            val payload = url.substringAfter(",")
            val mime = header.substringBefore(";").ifEmpty { "text/plain" }
            val bytes = if (header.endsWith(";base64")) Base64.decode(payload, Base64.DEFAULT)
            else URLDecoder.decode(payload, "UTF-8").toByteArray()
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
            val name = "fichier_" + System.currentTimeMillis() + "." + ext
            val extra = saveToDownloads(name, mime, bytes)
            if (extra != null) {
                if (!isPrivate) store.addDownload(name, "", extra)
                toast("Enregistré : $name")
            } else {
                toast("Échec de l'enregistrement")
            }
        } catch (e: Exception) {
            toast("Échec de l'enregistrement")
        }
    }

    /** Enregistre des octets dans le dossier Téléchargements. Retourne la référence stockée, ou null. */
    private fun saveToDownloads(name: String, mime: String, bytes: ByteArray): String? {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues()
            values.put(MediaStore.Downloads.DISPLAY_NAME, name)
            values.put(MediaStore.Downloads.MIME_TYPE, mime)
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            val out = contentResolver.openOutputStream(uri) ?: return null
            out.use { it.write(bytes) }
            return "uri:$uri"
        }
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        dir.mkdirs()
        var f = File(dir, name)
        var n = 1
        while (f.exists()) {
            f = File(dir, n.toString() + "_" + name)
            n++
        }
        f.writeBytes(bytes)
        val dm = getSystemService(DownloadManager::class.java)
        @Suppress("DEPRECATION")
        val id = dm.addCompletedDownload(name, name, true, mime, f.absolutePath, f.length(), prefs.downloadNotifications)
        return "dm:$id"
    }

    /** Pont JavaScript, utilisé uniquement pour enregistrer les liens blob: demandés par l'utilisateur. */
    inner class Bridge {
        @JavascriptInterface
        fun saveBlob(token: String, dataUrl: String, mime: String) {
            val req = blobRequests.remove(token) ?: return
            try {
                val b64 = dataUrl.substringAfter("base64,", "")
                if (b64.isEmpty()) {
                    runOnUiThread { toast("Téléchargement impossible") }
                    return
                }
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val m = if (mime.isNotEmpty()) mime else "application/octet-stream"
                val extra = saveToDownloads(req.name, m, bytes)
                runOnUiThread {
                    if (extra != null) {
                        if (!req.isPrivate) store.addDownload(req.name, "", extra)
                        toast("Enregistré : " + req.name)
                    } else {
                        toast("Échec de l'enregistrement")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { toast("Échec de l'enregistrement") }
            }
        }

        @JavascriptInterface
        fun fail(token: String, message: String) {
            if (blobRequests.remove(token) != null) {
                runOnUiThread { toast("Téléchargement impossible") }
            }
        }
    }

    // =====================================================================
    // Plein écran vidéo
    // =====================================================================

    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        customView = view
        customCallback = callback
        view.setBackgroundColor(Color.BLACK)
        (window.decorView as ViewGroup).addView(view, ViewGroup.LayoutParams(MATCH, MATCH))
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun hideCustomView() {
        val v = customView ?: return
        (window.decorView as ViewGroup).removeView(v)
        customView = null
        customCallback?.onCustomViewHidden()
        customCallback = null
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    // =====================================================================
    // Divers
    // =====================================================================

    private fun cleanUserAgent(ua: String): String =
        ua.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")

    private fun errorHtml(url: String, desc: String): String {
        val u = TextUtils.htmlEncode(url)
        val d = TextUtils.htmlEncode(desc)
        return """<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$ERROR_TITLE</title>
<style>body{font-family:sans-serif;padding:28px;color:#202124}h2{color:#d93025}a{color:#1a73e8;font-size:18px}</style>
</head><body><h2>$ERROR_TITLE</h2><p>$d</p><p style="word-break:break-all;color:#5f6368">$u</p>
<p><a href="$u">Réessayer</a></p></body></html>"""
    }

    private fun openExternal(url: String): Boolean {
        try {
            val intent = if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            else Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            if (url.startsWith("intent:")) {
                try {
                    val fb = Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url")
                    if (fb != null) current?.webView?.loadUrl(fb)
                } catch (e2: Exception) {
                    // ignoré
                }
            } else {
                toast("Aucune application pour ouvrir ce lien")
            }
        } catch (e: Exception) {
            // lien invalide : ignoré
        }
        return true
    }

    // =====================================================================
    // Clients WebView
    // =====================================================================

    private inner class Client(private val tab: Tab) : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val scheme = request.url.scheme?.lowercase()
            if (scheme == "http" || scheme == "https" || scheme == "about" ||
                scheme == "data" || scheme == "blob" || scheme == "javascript"
            ) return false
            // Applications externes (mailto:, tel:, intent:…) : seulement après un geste de l'utilisateur.
            if (!request.hasGesture()) return true
            return openExternal(request.url.toString())
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            tab.loading = true
            tab.progress = 0
            if (url != null) tab.url = url
            if (tab === current) updateUi()
        }

        override fun onPageFinished(view: WebView, url: String?) {
            tab.loading = false
            tab.progress = 100
            val u = url ?: view.url ?: ""
            tab.url = u
            val t = view.title
            if (!t.isNullOrBlank()) tab.title = t
            val web = u.startsWith("http://") || u.startsWith("https://")
            if (!tab.isPrivate && web && t != ERROR_TITLE) store.addHistory(tab.title, u)
            if (tab === current) updateUi()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            if (url != null && tab === current) {
                tab.url = url
                updateUi()
            }
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            val desc = error.description?.toString() ?: ""
            if (desc.contains("ERR_ABORTED")) return
            val failing = request.url.toString()
            view.loadDataWithBaseURL(failing, errorHtml(failing, desc), "text/html", "utf-8", failing)
        }

        override fun onReceivedHttpAuthRequest(
            view: WebView, handler: HttpAuthHandler, host: String?, realm: String?
        ) {
            val box = LinearLayout(this@MainActivity)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(20), dp(8), dp(20), 0)
            val user = EditText(this@MainActivity)
            user.hint = "Nom d'utilisateur"
            user.setSingleLine(true)
            val pass = EditText(this@MainActivity)
            pass.hint = "Mot de passe"
            pass.setSingleLine(true)
            pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(user)
            box.addView(pass)
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Connexion à " + (host ?: ""))
                .setMessage(realm ?: "")
                .setView(box)
                .setPositiveButton("Se connecter") { _, _ ->
                    handler.proceed(user.text.toString(), pass.text.toString())
                }
                .setNegativeButton("Annuler") { _, _ -> handler.cancel() }
                .setOnCancelListener { handler.cancel() }
                .show()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Évite le plantage de l'application : on recrée la vue de l'onglet.
            view.post { replaceWebView(tab) }
            return true
        }
    }

    private inner class Chrome(private val tab: Tab) : WebChromeClient() {

        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
            if (tab === current) updateUi()
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!title.isNullOrBlank()) tab.title = title
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: WebChromeClient.FileChooserParams
        ): Boolean = handleFileChooser(filePathCallback, fileChooserParams)

        override fun onPermissionRequest(request: PermissionRequest) {
            runOnUiThread { handleWebPermission(request) }
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String, callback: GeolocationPermissions.Callback
        ) {
            if (!prefs.allowLocation) {
                callback.invoke(origin, false, false)
                return
            }
            val host = Uri.parse(origin).host ?: origin
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Localisation")
                .setMessage(host + " souhaite connaître votre position.")
                .setPositiveButton("Autoriser") { _, _ ->
                    ensurePerms(
                        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        false
                    ) { ok -> callback.invoke(origin, ok, false) }
                }
                .setNegativeButton("Refuser") { _, _ -> callback.invoke(origin, false, false) }
                .setOnCancelListener { callback.invoke(origin, false, false) }
                .show()
        }

        override fun onCreateWindow(
            view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
        ): Boolean {
            if (!isUserGesture) return false // fenêtres publicitaires bloquées
            val nt = addTab(tab.isPrivate)
            val transport = resultMsg.obj as WebView.WebViewTransport
            transport.webView = nt.webView
            resultMsg.sendToTarget()
            selectTab(nt)
            return true
        }

        override fun onCloseWindow(window: WebView) {
            val t = tabs.firstOrNull { it.webView === window } ?: return
            content.post { closeTab(t) }
        }

        override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
            showCustomView(view, callback)
        }

        override fun onHideCustomView() {
            hideCustomView()
        }
    }
}
