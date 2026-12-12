
package com.bongonandesu.balancher

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    // Android標準ファイル選択機能
    private lateinit var filePickerLauncher: ActivityResultLauncher<Array<String>>

    // HTML側からのファイル選択要求を保持
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ファイル選択ランチャーを登録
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

        // URLの処理
        webView.webViewClient = object : WebViewClient() {

            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest
            ): Boolean {
                return handleUrl(request.url.toString())
            }

            @Suppress("DEPRECATION")
            override fun shouldOverrideUrlLoading(
                view: WebView,
                url: String
            ): Boolean {
                return handleUrl(url)
            }
        }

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

        // 戻るボタン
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

    // URLを判定して処理
    private fun handleUrl(url: String): Boolean {

        // Android向けintent:// URL
        if (url.startsWith("intent://", ignoreCase = true)) {
            return openIntentUrl(url)
        }

        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase() ?: return false

        // 通常のWebページはWebView内で開く
        if (scheme == "http" || scheme == "https") {
            return false
        }

        // WebView内部で扱うURLはそのまま通す
        if (
            scheme == "file" ||
            scheme == "about" ||
            scheme == "javascript" ||
            scheme == "data"
        ) {
            return false
        }

        // その他のURLスキームはAndroid側で開く
        try {
            val intent = Intent(Intent.ACTION_VIEW, uri)
            startActivity(intent)
        } catch (e: Exception) {
            showToast("このリンクを開けませんでした")
        }

        return true
    }

    // intent:// URLをAndroidのIntentに変換して起動
    private fun openIntentUrl(url: String): Boolean {

        try {
            val intent = Intent.parseUri(
                url,
                Intent.URI_INTENT_SCHEME
            )

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

            try {
                startActivity(intent)
                return true

            } catch (e: ActivityNotFoundException) {

                // 指定ブラウザが見つからない場合、
                // HTML側で設定された代替URLを開く
                val fallbackUrl =
                    intent.getStringExtra("browser_fallback_url")

                if (!fallbackUrl.isNullOrBlank()) {
                    val fallbackIntent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(fallbackUrl)
                    )
                    startActivity(fallbackIntent)
                    return true
                }

                showToast("指定されたブラウザを起動できませんでした")
                return true
            }

        } catch (e: Exception) {
            showToast("リンクを開けませんでした")
            return true
        }
    }

    private fun showToast(message: String) {
        Toast.makeText(
            this,
            message,
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    // HTMLアプリを読み込む
    private fun loadApp(shareUrl: String?, shareTitle: String?) {
        val q = StringBuilder()

        if (shareUrl != null) {
            q.append("?url=").append(Uri.encode(shareUrl))
            q.append("&title=").append(
                Uri.encode(shareTitle ?: shareUrl)
            )
        }

        webView.loadUrl(
            "file:///android_asset/index.html" + q.toString()
        )
    }

    // 共有（ACTION_SEND）を受け取る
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

    // HTML側から呼び出す機能
    inner class Bridge {

        // JSから: Native.launch(url, packageName)
        @JavascriptInterface
        fun launch(url: String, pkg: String) {
            runOnUiThread {
                try {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(url)
                    )

                    if (pkg.isNotBlank()) {
                        intent.setPackage(pkg)
                    }

                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)

                } catch (e: Exception) {
                    showToast("起動できませんでした: " + e.message)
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
