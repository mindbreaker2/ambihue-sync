package io.github.doc_clemens.ambihue

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.graphics.Color
import android.webkit.*
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayInputStream

/**
 * Reuses the existing authenticated configuration API and page, so TV and phone
 * edit the same Prefs. No JS bridge, external web navigation or token bypass.
 */
class SettingsActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var error: LinearLayout
    private val base = "http://127.0.0.1:${WebConfig.PORT}"

    private fun allowed(uri: Uri): Boolean =
        uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port == WebConfig.PORT &&
            uri.userInfo == null && (uri.path == "/" || uri.path?.startsWith("/api/") == true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SyncService.start(this)
        val root = android.widget.FrameLayout(this)
        web = WebView(this).apply {
            setBackgroundColor(Color.rgb(19, 21, 33))
            isFocusable = true
            isFocusableInTouchMode = true
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !allowed(request.url) || request.url.path != "/"
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    if (allowed(request.url)) return null
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()))
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                    if (request.isForMainFrame) showError()
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) showError()
                }
            }
        }
        error = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            val d = resources.displayMetrics.density
            setPadding((48*d).toInt(), 0, (48*d).toInt(), 0)
            setBackgroundColor(Color.rgb(19,21,33))
            addView(TextView(this@SettingsActivity).apply {
                text = getString(R.string.settings_unavailable); textSize = 22f; setTextColor(Color.WHITE)
                gravity = android.view.Gravity.CENTER
            })
            addView(Button(this@SettingsActivity).apply {
                text = getString(R.string.settings_retry); setOnClickListener { load() }
            })
            addView(Button(this@SettingsActivity).apply {
                text = getString(R.string.settings_back); setOnClickListener { finish() }
            })
        }
        root.addView(web, android.widget.FrameLayout.LayoutParams(-1,-1))
        root.addView(error, android.widget.FrameLayout.LayoutParams(-1,-1))
        setContentView(root)
        load()
    }

    private fun load() {
        error.visibility = android.view.View.GONE
        web.visibility = android.view.View.VISIBLE
        web.requestFocus()
        val token = Prefs(this).webToken
        web.loadUrl("$base/?tv=1&t=${Uri.encode(token)}")
    }
    private fun showError() {
        web.visibility = android.view.View.GONE
        error.visibility = android.view.View.VISIBLE
        error.getChildAt(1).requestFocus()
    }
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if(error.visibility == android.view.View.VISIBLE) { finish(); return }
        web.evaluateJavascript("window.ambihueBack ? window.ambihueBack() : false") { handled ->
            if (handled != "true") finish()
        }
    }
    override fun onPause() { web.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); if (::web.isInitialized) web.onResume() }
    override fun onDestroy() { web.stopLoading(); web.destroy(); super.onDestroy() }
}
