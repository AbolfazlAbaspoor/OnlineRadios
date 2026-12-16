package com.abolfazl.onlineradios

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/**
 * Shows a GitHub page inside the app, so the browser does not open. Only github.com pages are allowed.
 * Used for the sign-in code page.
 */
class WebPageActivity : AppCompatActivity() {

    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = intent.getStringExtra(EXTRA_TITLE) ?: "GitHub"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true // GitHub's page needs it
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val host = uri.host.orEmpty()
                val ok = uri.scheme == "https" && (host == "github.com" || host.endsWith(".github.com"))
                return !ok // anything else is not opened
            }

            override fun onPageFinished(view: WebView, url: String) {
                title = view.title ?: title
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })
        val url = intent.getStringExtra(EXTRA_URL)
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else if (url != null && Uri.parse(url).host?.endsWith("github.com") == true) web.loadUrl(url)
        else finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
    }
}
