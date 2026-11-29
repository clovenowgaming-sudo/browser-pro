package com.browserpro.app

import android.webkit.WebView

data class BrowserTab(
    val webView: WebView,
    var title: String = "Tab Baru",
    var url: String = "",
    val isIncognito: Boolean = false
)
