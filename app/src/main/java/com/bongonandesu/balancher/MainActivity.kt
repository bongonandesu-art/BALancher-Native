
package com.bongonandesu.balancher

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    // ファイル選択結果を受け取る
    private lateinit var filePickerLauncher: ActivityResultLauncher<Array<String>>

    // HTML側からのファイル選択要求を保持
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Android標準ファイル選択機能
        filePickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            filePathCallback?.onReceiveValue(
                if (uri != null) arrayOf(uri) else null
            )
            filePathCallback = null
        }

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

        // ファイル選択機能付きWebChromeClient
        webView.webChromeClient = object : WebChromeClient() {

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {

                // 前回の選択要求が残っていれば解除
                this@MainActivity.filePathCallback?.onReceiveValue(null)

                this@MainActivity.filePathCallback = filePathCallback

                try {
                    // JSON・HTMLなどのファイルを選択
                    filePickerLauncher.launch(arrayOf("*/*"))
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback?.onReceiveValue(null)
                    this@MainActivity.filePathCallback = null
                    return false
                }

                return true
            }
        }

        webView.addJavascriptInterface(Bridge(), "Native")

        // 通常起動
        loadApp(null, null)

        // 共有（ACTION_SEND）で起動された場合
        handleShareIntent(intent)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (webView.canGoBack()) {
                        webView.goBack()
                    } else {
                        finish()
                    }
                }
            }
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun loadApp(shareUrl: String?, shareTitle: String?) {
        val q = StringBuilder()

        if (shareUrl != null) {
            q.append("?url=").append(Uri.encode(shareUrl))
            q.append("&title=").append(Uri.encode(shareTitle ?: shareUrl))
        }

        webView.loadUrl("file:///android_asset/index.html" + q.toString())
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_SEND) return
        if (intent.type != "text/plain") return

        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)

        // テキストから最初のURLを抽出
        val url = Regex("(https?://\\S+|file:///\\S+)")
            .find(text)?.value ?: text

        loadApp(url, title)
    }

    inner class Bridge {

        // JS から: Native.launch(url, packageName)
        @JavascriptInterface
        fun launch(url: String, pkg: String) {
            runOnUiThread {
                try {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))

                    if (pkg.isNotBlank()) {
                        i.setPackage(pkg)
                    }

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

    override fun onDestroy() {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = null
        super.onDestroy()
    }
}
