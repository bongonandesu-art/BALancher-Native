package com.bongonandesu.balancher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowFileAccessFromFileURLs = true
            allowUniversalAccessFromFileURLs = true
            mediaPlaybackRequiresUserGesture = false
        }

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(Bridge(), "Native")

        // 通常起動
        loadApp(null, null)

        // 共有（ACTION_SEND）で起動された場合
        handleShareIntent(intent)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack() else finish()
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun loadApp(shareUrl: String?, shareTitle: String?) {
        val q = StringBuilder()
        if (shareUrl != null) {
            q.append("?url=").append(android.net.Uri.encode(shareUrl))
            q.append("&title=").append(android.net.Uri.encode(shareTitle ?: shareUrl))
        }
        webView.loadUrl("file:///android_asset/index.html" + q.toString())
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_SEND) return
        if (intent.type != "text/plain") return
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        // テキストから最初のURLを抽出
        val url = Regex("(https?://\\S+|file:///\\S+)").find(text)?.value ?: text
        loadApp(url, title)
    }

    inner class Bridge {
        // JS から: Native.launch(url, packageName)
        @JavascriptInterface
        fun launch(url: String, pkg: String) {
            runOnUiThread {
                try {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    if (pkg.isNotBlank()) i.setPackage(pkg)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(i)
                } catch (e: Exception) {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "起動できませんでした: " + e.message,
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }
}