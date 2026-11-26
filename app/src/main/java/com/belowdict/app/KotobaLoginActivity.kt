package com.belowdict.app

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import com.belowdict.app.data.KotobaDecks

/**
 * Signs in to kotobaweb.com (Discord login) in a WebView and keeps its session cookie, which the
 * KotobaWeb API needs for reading and editing decks. The password is typed into Discord's own page;
 * the app only keeps the kotobaweb.com cookie.
 */
class KotobaLoginActivity : ComponentActivity() {

    private var done = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        // start from a clean kotobaweb session so an old, expired cookie isn't picked up
        cm.setCookie(KotobaDecks.BASE, "connect.sid=; Max-Age=0")
        val web = WebView(this)
        cm.setAcceptThirdPartyCookies(web, true)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false
            override fun onPageFinished(view: WebView, url: String) { check(url) }
        }
        setContentView(web)
        web.loadUrl(KotobaDecks.BASE + "/api/login")
    }

    /** The login callback redirects to /dashboard once the session cookie is set. */
    private fun check(url: String) {
        if (done || !url.startsWith(KotobaDecks.BASE) || "/dashboard" !in url) return
        val cookie = CookieManager.getInstance().getCookie(KotobaDecks.BASE) ?: return
        if ("connect.sid=" !in cookie) return
        done = true
        CookieManager.getInstance().flush()
        App.settings.kotobaCookie = cookie
        App.showToast("Signed in to KotobaWeb")
        finish()
    }
}
