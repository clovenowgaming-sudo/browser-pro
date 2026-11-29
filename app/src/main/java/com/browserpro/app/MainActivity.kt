package com.browserpro.app

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var etUrl: EditText
    private lateinit var btnBack: TextView
    private lateinit var btnForward: TextView
    private lateinit var btnReload: TextView
    private lateinit var btnTabs: TextView
    private lateinit var btnMenu: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var webViewContainer: FrameLayout
    private lateinit var devToolsContainer: FrameLayout
    private lateinit var prefsManager: PrefsManager

    private var devToolsView: View? = null
    private var devToolsVisible = false
    private var currentDevToolsTab = "console" // console | elements | network

    private val tabs = mutableListOf<BrowserTab>()
    private var currentIndex = -1

    private val consoleLog = SpannableStringBuilder()
    private val networkLog = SpannableStringBuilder()
    private var lastElementsHtml = ""
    private val MAX_DISPLAY_CHARS = 300_000

    private var desktopMode = false

    private val desktopUA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefsManager = PrefsManager(this)

        etUrl = findViewById(R.id.etUrl)
        btnBack = findViewById(R.id.btnBack)
        btnForward = findViewById(R.id.btnForward)
        btnReload = findViewById(R.id.btnReload)
        btnTabs = findViewById(R.id.btnTabs)
        btnMenu = findViewById(R.id.btnMenu)
        progressBar = findViewById(R.id.progressBar)
        webViewContainer = findViewById(R.id.webViewContainer)
        devToolsContainer = findViewById(R.id.devToolsContainer)

        btnBack.setOnClickListener { currentWebView()?.let { if (it.canGoBack()) it.goBack() } }
        btnForward.setOnClickListener { currentWebView()?.let { if (it.canGoForward()) it.goForward() } }
        btnReload.setOnClickListener {
            currentWebView()?.let { wv ->
                if (wv.progress in 1..99) wv.stopLoading() else wv.reload()
            }
        }
        btnTabs.setOnClickListener { showTabSwitcher() }
        btnMenu.setOnClickListener { showMainMenu(it) }

        etUrl.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO || (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)) {
                loadInput(etUrl.text.toString())
                true
            } else false
        }

        addNewTab(incognito = false, url = "https://www.google.com")
    }

    private fun currentWebView(): WebView? = tabs.getOrNull(currentIndex)?.webView

    // ---------- Tab management ----------

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(incognito: Boolean): WebView {
        val wv = WebView(this)
        wv.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.cacheMode = if (incognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT

        wv.setDownloadListener { url, _, contentDisposition, mimetype, _ ->
            startDownload(url, contentDisposition, mimetype)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        true
                    } catch (e: Exception) {
                        true
                    }
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (view == currentWebView()) {
                    progressBar.visibility = View.VISIBLE
                    etUrl.setText(url)
                }
                findTab(view)?.url = url ?: ""
                updateNavButtons()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view == currentWebView()) {
                    progressBar.visibility = View.GONE
                }
                val tab = findTab(view)
                if (tab != null && !tab.isIncognito) {
                    prefsManager.addHistory(tab.title, url ?: "")
                }
                updateNavButtons()
                refreshTabCount()
            }

            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                request?.let { appendNetworkLog("${it.method}  ${it.url}") }
                return super.shouldInterceptRequest(view, request)
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (view == currentWebView()) {
                    progressBar.progress = newProgress
                    progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                findTab(view)?.title = title ?: "Tab Baru"
                if (view == currentWebView()) refreshTabCount()
            }

            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                consoleMessage?.let {
                    val source = it.sourceId() ?: ""
                    val shortSource = if (source.length > 30) source.takeLast(30) else source
                    val line = "[${it.messageLevel()}] ${it.message()}  ($shortSource:${it.lineNumber()})\n"
                    val color = when (it.messageLevel()) {
                        ConsoleMessage.MessageLevel.ERROR -> android.graphics.Color.parseColor("#F28B82")
                        ConsoleMessage.MessageLevel.WARNING -> android.graphics.Color.parseColor("#FDD663")
                        else -> android.graphics.Color.parseColor("#D4D4D4")
                    }
                    appendConsoleLog(line, color)
                }
                return true
            }
        }

        return wv
    }

    private fun findTab(wv: WebView?): BrowserTab? = tabs.firstOrNull { it.webView == wv }

    private fun addNewTab(incognito: Boolean, url: String = "https://www.google.com") {
        val wv = createWebView(incognito)
        val tab = BrowserTab(webView = wv, title = "Tab Baru", url = url, isIncognito = incognito)
        tabs.add(tab)
        switchToTab(tabs.size - 1)
        wv.loadUrl(url)
    }

    private fun switchToTab(index: Int) {
        if (index !in tabs.indices) return
        webViewContainer.removeAllViews()
        currentIndex = index
        val tab = tabs[index]
        (tab.webView.parent as? ViewGroup)?.removeView(tab.webView)
        webViewContainer.addView(tab.webView)
        etUrl.setText(tab.url)
        updateNavButtons()
        refreshTabCount()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs[index]
        webViewContainer.removeView(tab.webView)
        tab.webView.destroy()
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            addNewTab(incognito = false)
        } else {
            val newIndex = if (currentIndex >= tabs.size) tabs.size - 1 else currentIndex
            switchToTab(newIndex)
        }
    }

    private fun refreshTabCount() {
        btnTabs.text = tabs.size.toString()
    }

    private fun updateNavButtons() {
        val wv = currentWebView()
        val canBack = wv?.canGoBack() == true
        val canForward = wv?.canGoForward() == true
        btnBack.alpha = if (canBack) 1f else 0.35f
        btnForward.alpha = if (canForward) 1f else 0.35f
    }

    private fun showTabSwitcher() {
        val recyclerView = RecyclerView(this)
        recyclerView.layoutManager = LinearLayoutManager(this)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Tab (${tabs.size})")
            .setView(recyclerView)
            .setPositiveButton("Tab Baru") { d, _ -> addNewTab(false); d.dismiss() }
            .setNegativeButton("Tutup", null)
            .create()
        recyclerView.adapter = TabAdapter(
            tabs,
            onSelect = { idx -> switchToTab(idx); dialog.dismiss() },
            onClose = { idx -> closeTab(idx); dialog.dismiss(); showTabSwitcher() }
        )
        dialog.show()
    }

    // ---------- Address bar ----------

    private fun loadInput(input: String) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        val hasScheme = trimmed.startsWith("http://") || trimmed.startsWith("https://")
        val looksLikeUrl = !trimmed.contains(" ") && trimmed.contains(".")
        val finalUrl = when {
            hasScheme -> trimmed
            looksLikeUrl -> "https://$trimmed"
            else -> {
                val base = when (prefsManager.getSearchEngine()) {
                    "bing" -> "https://www.bing.com/search?q="
                    "duckduckgo" -> "https://duckduckgo.com/?q="
                    else -> "https://www.google.com/search?q="
                }
                base + Uri.encode(trimmed)
            }
        }
        currentWebView()?.loadUrl(finalUrl)
    }

    // ---------- Menu ----------

    private fun showMainMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menuInflater.inflate(R.menu.main_menu, popup.menu)
        popup.menu.findItem(R.id.menu_desktop_site)?.isChecked = desktopMode
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.menu_new_tab -> { addNewTab(false); true }
                R.id.menu_new_incognito -> { addNewTab(true); true }
                R.id.menu_bookmark_add -> { addCurrentBookmark(); true }
                R.id.menu_bookmarks -> { showBookmarks(); true }
                R.id.menu_history -> { showHistory(); true }
                R.id.menu_find -> { showFindInPage(); true }
                R.id.menu_desktop_site -> { toggleDesktopSite(); true }
                R.id.menu_devtools -> { toggleDevTools(); true }
                R.id.menu_share -> { shareCurrentUrl(); true }
                R.id.menu_search_engine -> { chooseSearchEngine(); true }
                else -> false
            }
        }
        popup.show()
    }

    private fun addCurrentBookmark() {
        val wv = currentWebView() ?: return
        prefsManager.addBookmark(wv.title ?: wv.url ?: "Bookmark", wv.url ?: "")
        Toast.makeText(this, "Ditambahkan ke bookmark", Toast.LENGTH_SHORT).show()
    }

    private fun showBookmarks() {
        val items = prefsManager.getBookmarks()
        if (items.isEmpty()) {
            Toast.makeText(this, "Belum ada bookmark", Toast.LENGTH_SHORT).show()
            return
        }
        val titles = items.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Bookmark")
            .setItems(titles) { _, which -> currentWebView()?.loadUrl(items[which].second) }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showHistory() {
        val items = prefsManager.getHistory()
        if (items.isEmpty()) {
            Toast.makeText(this, "Riwayat kosong", Toast.LENGTH_SHORT).show()
            return
        }
        val titles = items.map { "${it.first}\n${it.second}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Riwayat")
            .setItems(titles) { _, which -> currentWebView()?.loadUrl(items[which].second) }
            .setNeutralButton("Hapus Semua") { _, _ -> prefsManager.clearHistory() }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showFindInPage() {
        val input = EditText(this)
        input.hint = "Kata yang dicari"
        val wv = currentWebView()
        AlertDialog.Builder(this)
            .setTitle("Cari di Halaman")
            .setView(input)
            .setPositiveButton("Cari") { _, _ ->
                val q = input.text.toString()
                if (q.isNotEmpty()) {
                    wv?.setFindListener { active, numberOfMatches, _ ->
                        Toast.makeText(this, "$active / $numberOfMatches hasil", Toast.LENGTH_SHORT).show()
                    }
                    wv?.findAllAsync(q)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun toggleDesktopSite() {
        desktopMode = !desktopMode
        val wv = currentWebView() ?: return
        wv.settings.userAgentString = if (desktopMode) desktopUA else null
        wv.reload()
    }

    private fun shareCurrentUrl() {
        val url = currentWebView()?.url ?: return
        val intent = Intent(Intent.ACTION_SEND)
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(intent, "Bagikan lewat"))
    }

    private fun chooseSearchEngine() {
        val engines = arrayOf("Google", "Bing", "DuckDuckGo")
        val values = arrayOf("google", "bing", "duckduckgo")
        val current = values.indexOf(prefsManager.getSearchEngine()).let { if (it < 0) 0 else it }
        AlertDialog.Builder(this)
            .setTitle("Mesin Pencari")
            .setSingleChoiceItems(engines, current) { dialog, which ->
                prefsManager.setSearchEngine(values[which])
                dialog.dismiss()
            }
            .show()
    }

    private fun startDownload(url: String, contentDisposition: String?, mimetype: String?) {
        try {
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(mimetype)
            request.addRequestHeader("User-Agent", currentWebView()?.settings?.userAgentString)
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            val filename = URLUtil.guessFileName(url, contentDisposition, mimetype)
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename)
            val dm = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(this, "Mengunduh $filename", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengunduh: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- DevTools / Console (F12) ----------

    private fun toggleDevTools() {
        if (devToolsVisible) {
            devToolsContainer.visibility = View.GONE
            devToolsVisible = false
            return
        }
        if (devToolsView == null) {
            devToolsView = layoutInflater.inflate(R.layout.devtools_panel, devToolsContainer, false)
            devToolsContainer.addView(devToolsView)
            setupDevToolsPanel(devToolsView!!)
        }
        devToolsContainer.visibility = View.VISIBLE
        val params = devToolsContainer.layoutParams
        params.height = (resources.displayMetrics.heightPixels * 0.42).toInt()
        devToolsContainer.layoutParams = params
        devToolsVisible = true
        selectDevToolsTab("console")
    }

    private fun setupDevToolsPanel(view: View) {
        val tabConsole = view.findViewById<TextView>(R.id.tabConsole)
        val tabElements = view.findViewById<TextView>(R.id.tabElements)
        val tabStyles = view.findViewById<TextView>(R.id.tabStyles)
        val tabStorage = view.findViewById<TextView>(R.id.tabStorage)
        val tabSources = view.findViewById<TextView>(R.id.tabSources)
        val tabNetwork = view.findViewById<TextView>(R.id.tabNetwork)
        val btnCopy = view.findViewById<TextView>(R.id.btnCopy)
        val btnAction = view.findViewById<TextView>(R.id.btnAction)
        val btnClear = view.findViewById<TextView>(R.id.btnClearLog)
        val btnClose = view.findViewById<TextView>(R.id.btnCloseDevTools)
        val etInput = view.findViewById<EditText>(R.id.etConsoleInput)
        val btnRun = view.findViewById<TextView>(R.id.btnRunJs)

        tabConsole.setOnClickListener { selectDevToolsTab("console") }
        tabElements.setOnClickListener { selectDevToolsTab("elements") }
        tabStyles.setOnClickListener { selectDevToolsTab("styles") }
        tabStorage.setOnClickListener { selectDevToolsTab("storage") }
        tabSources.setOnClickListener { selectDevToolsTab("sources") }
        tabNetwork.setOnClickListener { selectDevToolsTab("network") }
        btnClose.setOnClickListener { toggleDevTools() }
        btnCopy.setOnClickListener { copyCurrentLogToClipboard() }

        btnAction.setOnClickListener {
            when (currentDevToolsTab) {
                "elements" -> openEditElementsDialog()
                "styles" -> openAddCssDialog()
            }
        }

        btnClear.setOnClickListener {
            when (currentDevToolsTab) {
                "console" -> { consoleLog.clear(); renderDevToolsContent() }
                "network" -> { networkLog.clear(); renderDevToolsContent() }
                "elements" -> fetchElements()
                "sources" -> fetchSources()
                "styles" -> resetCustomCss()
                "storage" -> clearStorageAll()
            }
        }

        val runJs = {
            val code = etInput.text.toString()
            if (code.isNotBlank()) {
                appendConsoleLog("> $code\n", android.graphics.Color.parseColor("#9CDCFE"))
                currentWebView()?.evaluateJavascript(code) { result ->
                    appendConsoleLog("< ${unescapeJs(result)}\n", android.graphics.Color.parseColor("#4EC9B0"))
                }
                etInput.setText("")
            }
        }
        btnRun.setOnClickListener { runJs() }
        etInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_SEND || (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)) {
                runJs(); true
            } else false
        }
    }

    private fun selectDevToolsTab(tab: String) {
        currentDevToolsTab = tab
        val view = devToolsView ?: return
        val inputBar = view.findViewById<View>(R.id.consoleInputBar)
        inputBar.visibility = if (tab == "console") View.VISIBLE else View.GONE

        val highlight = android.graphics.Color.parseColor("#FFFFFF")
        val normal = android.graphics.Color.parseColor("#AAAAAA")
        view.findViewById<TextView>(R.id.tabConsole).setTextColor(if (tab == "console") highlight else normal)
        view.findViewById<TextView>(R.id.tabElements).setTextColor(if (tab == "elements") highlight else normal)
        view.findViewById<TextView>(R.id.tabStyles).setTextColor(if (tab == "styles") highlight else normal)
        view.findViewById<TextView>(R.id.tabStorage).setTextColor(if (tab == "storage") highlight else normal)
        view.findViewById<TextView>(R.id.tabSources).setTextColor(if (tab == "sources") highlight else normal)
        view.findViewById<TextView>(R.id.tabNetwork).setTextColor(if (tab == "network") highlight else normal)

        val btnAction = view.findViewById<TextView>(R.id.btnAction)
        val btnClear = view.findViewById<TextView>(R.id.btnClearLog)

        when (tab) {
            "elements" -> {
                btnAction.visibility = View.VISIBLE; btnAction.text = "Edit"
                btnClear.visibility = View.VISIBLE; btnClear.text = "Refresh"
                fetchElements()
            }
            "styles" -> {
                btnAction.visibility = View.VISIBLE; btnAction.text = "+ CSS"
                btnClear.visibility = View.VISIBLE; btnClear.text = "Reset"
                fetchStyles()
            }
            "storage" -> {
                btnAction.visibility = View.GONE
                btnClear.visibility = View.VISIBLE; btnClear.text = "Hapus"
                fetchStorage()
            }
            "sources" -> {
                btnAction.visibility = View.GONE
                btnClear.visibility = View.VISIBLE; btnClear.text = "Refresh"
                fetchSources()
            }
            else -> {
                btnAction.visibility = View.GONE
                btnClear.visibility = View.VISIBLE; btnClear.text = "Clear"
                renderDevToolsContent()
            }
        }
    }

    private fun safeDisplay(raw: String): String {
        return if (raw.length > MAX_DISPLAY_CHARS)
            raw.substring(0, MAX_DISPLAY_CHARS) + "\n\n... (dipotong, konten terlalu panjang)"
        else raw
    }

    private fun jsQuote(s: String): String = JSONObject.quote(s)

    private fun copyCurrentLogToClipboard() {
        val view = devToolsView ?: return
        val text = view.findViewById<TextView>(R.id.tvLog).text.toString()
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("devtools", text))
        Toast.makeText(this, "Disalin ke clipboard", Toast.LENGTH_SHORT).show()
    }

    private fun fetchElements() {
        val view = devToolsView ?: return
        val tv = view.findViewById<TextView>(R.id.tvLog)
        currentWebView()?.evaluateJavascript(
            "(function(){return document.documentElement.outerHTML;})();"
        ) { result ->
            lastElementsHtml = unescapeJs(result)
            if (currentDevToolsTab == "elements") tv.text = safeDisplay(lastElementsHtml)
        }
    }

    private fun openEditElementsDialog() {
        val input = EditText(this)
        input.setText(lastElementsHtml)
        input.minLines = 10
        input.maxLines = 20
        input.gravity = Gravity.TOP
        val scroll = ScrollView(this)
        scroll.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Edit HTML (hanya lokal, hilang saat reload)")
            .setView(scroll)
            .setPositiveButton("Terapkan") { _, _ ->
                val edited = input.text.toString()
                currentWebView()?.evaluateJavascript(
                    "(function(){ try { document.documentElement.outerHTML = ${jsQuote(edited)}; return 'ok'; } " +
                        "catch(e) { return 'error: ' + e.message; } })();"
                ) { result ->
                    val r = unescapeJs(result)
                    if (r.startsWith("error")) {
                        Toast.makeText(this, r, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "Perubahan diterapkan (lokal)", Toast.LENGTH_SHORT).show()
                    }
                    fetchElements()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun fetchStyles() {
        val view = devToolsView ?: return
        val tv = view.findViewById<TextView>(R.id.tvLog)
        currentWebView()?.evaluateJavascript(
            "(function(){var t=document.getElementById('__browserpro_style__'); return t ? t.innerHTML : '';})();"
        ) { result ->
            val css = unescapeJs(result)
            if (currentDevToolsTab == "styles") {
                tv.text = if (css.isBlank())
                    "/* Belum ada CSS kustom.\n   Tekan \"+ CSS\" untuk menambahkan gaya baru.\n   Perubahan hanya berlaku lokal, hilang saat reload. */"
                else css
            }
        }
    }

    private fun openAddCssDialog() {
        val input = EditText(this)
        input.hint = "contoh: body { background: #000; color: #0f0; }"
        input.minLines = 6
        input.maxLines = 14
        input.gravity = Gravity.TOP
        val scroll = ScrollView(this)
        scroll.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Tambah CSS (hanya lokal)")
            .setView(scroll)
            .setPositiveButton("Terapkan") { _, _ ->
                val css = input.text.toString()
                if (css.isNotBlank()) {
                    currentWebView()?.evaluateJavascript(
                        "(function(css){ var t=document.getElementById('__browserpro_style__'); " +
                            "if(!t){ t=document.createElement('style'); t.id='__browserpro_style__'; document.head.appendChild(t); } " +
                            "t.innerHTML += css; })(${jsQuote(css)});"
                    ) { fetchStyles() }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun resetCustomCss() {
        currentWebView()?.evaluateJavascript(
            "(function(){var t=document.getElementById('__browserpro_style__'); if(t) t.remove();})();"
        ) { fetchStyles() }
    }

    private fun fetchStorage() {
        val view = devToolsView ?: return
        val tv = view.findViewById<TextView>(R.id.tvLog)
        val js = """
            (function(){
                var out = '== localStorage ==\n';
                try { for (var i=0;i<localStorage.length;i++){ var k=localStorage.key(i); out += k + ' = ' + localStorage.getItem(k) + '\n'; } }
                catch(e) { out += '(tidak bisa diakses)\n'; }
                out += '\n== sessionStorage ==\n';
                try { for (var i=0;i<sessionStorage.length;i++){ var k=sessionStorage.key(i); out += k + ' = ' + sessionStorage.getItem(k) + '\n'; } }
                catch(e) { out += '(tidak bisa diakses)\n'; }
                out += '\n== cookies ==\n' + document.cookie;
                return out;
            })();
        """.trimIndent()
        currentWebView()?.evaluateJavascript(js) { result ->
            if (currentDevToolsTab == "storage") tv.text = safeDisplay(unescapeJs(result))
        }
    }

    private fun clearStorageAll() {
        val js = """
            (function(){
                try { localStorage.clear(); } catch(e) {}
                try { sessionStorage.clear(); } catch(e) {}
                document.cookie.split(';').forEach(function(c){
                    document.cookie = c.replace(/^ +/, '').replace(/=.*/, '=;expires=Thu, 01 Jan 1970 00:00:00 GMT;path=/');
                });
            })();
        """.trimIndent()
        currentWebView()?.evaluateJavascript(js) {
            Toast.makeText(this, "Storage & cookie dibersihkan (lokal)", Toast.LENGTH_SHORT).show()
            fetchStorage()
        }
    }

    private fun fetchSources() {
        val view = devToolsView ?: return
        val tv = view.findViewById<TextView>(R.id.tvLog)
        val js = """
            (function(){
                var out = '';
                var scripts = document.getElementsByTagName('script');
                for (var i=0;i<scripts.length;i++){
                    var s = scripts[i];
                    if (s.src) { out += '[eksternal] ' + s.src + '\n'; }
                    else if (s.innerHTML.trim().length) { out += '[inline #' + i + ']\n' + s.innerHTML + '\n\n'; }
                }
                return out || '(tidak ada script ditemukan)';
            })();
        """.trimIndent()
        currentWebView()?.evaluateJavascript(js) { result ->
            if (currentDevToolsTab == "sources") tv.text = safeDisplay(unescapeJs(result))
        }
    }

    private fun renderDevToolsContent() {
        val view = devToolsView ?: return
        val tv = view.findViewById<TextView>(R.id.tvLog)
        tv.text = when (currentDevToolsTab) {
            "console" -> consoleLog
            "network" -> networkLog
            else -> tv.text
        }
        val scroll = view.findViewById<ScrollView>(R.id.scrollLog)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun appendConsoleLog(text: String, color: Int) {
        val start = consoleLog.length
        consoleLog.append(text)
        consoleLog.setSpan(ForegroundColorSpan(color), start, consoleLog.length, 0)
        if (currentDevToolsTab == "console") renderDevToolsContent()
    }

    private fun appendNetworkLog(text: String) {
        val start = networkLog.length
        networkLog.append("$text\n")
        networkLog.setSpan(
            ForegroundColorSpan(android.graphics.Color.parseColor("#9CDCFE")),
            start, networkLog.length, 0
        )
        if (currentDevToolsTab == "network") renderDevToolsContent()
    }

    private fun unescapeJs(raw: String?): String {
        if (raw == null) return "undefined"
        var s = raw
        if (s.startsWith("\"") && s.endsWith("\"") && s.length >= 2) {
            s = s.substring(1, s.length - 1)
        }
        return s.replace("\\n", "\n").replace("\\t", "\t")
            .replace("\\\"", "\"").replace("\\\\", "\\")
    }

    // ---------- Back press ----------

    override fun onBackPressed() {
        when {
            devToolsVisible -> toggleDevTools()
            currentWebView()?.canGoBack() == true -> currentWebView()?.goBack()
            tabs.size > 1 -> closeTab(currentIndex)
            else -> super.onBackPressed()
        }
    }

    override fun onDestroy() {
        tabs.forEach { it.webView.destroy() }
        super.onDestroy()
    }
}
