package com.bongonandesu.balancher

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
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

    // HTMLファイル選択
    private lateinit var htmlPickerLauncher: ActivityResultLauncher<Array<String>>

    // JSON・HTMLバックアップなどのファイル選択
    private lateinit var filePickerLauncher: ActivityResultLauncher<Array<String>>

    // JSONバックアップ保存
    private lateinit var jsonExportLauncher: ActivityResultLauncher<String>
    private var pendingJsonText: String? = null

    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // HTMLファイル選択用ランチャー
        htmlPickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )

                    val fileName = getDisplayName(uri)

                    if (
                        !fileName.endsWith(".html", true) &&
                        !fileName.endsWith(".htm", true)
                    ) {
                        showToast("HTMLファイルを選択してください")
                    } else {
                        val uriText = org.json.JSONObject.quote(uri.toString())
                        val nameText = org.json.JSONObject.quote(fileName)

                        webView.evaluateJavascript(
                            "window.onNativeHtmlPicked($uriText, $nameText);",
                            null
                        )
                    }
                } catch (e: Exception) {
                    showToast("ファイルを読み取れませんでした")
                }
            }
        }

        // WebViewの通常のファイル選択用ランチャー
        filePickerLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri ->
            filePathCallback?.onReceiveValue(
                if (uri != null) arrayOf(uri) else null
            )
            filePathCallback = null
        }

        // JSON保存先の選択画面
        jsonExportLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            val jsonText = pendingJsonText
            pendingJsonText = null

            if (uri == null) {
                showToast("JSON保存をキャンセルしました")
                return@registerForActivityResult
            }

            if (jsonText == null) {
                showToast("保存するデータがありません")
                return@registerForActivityResult
            }

            try {
                val outputStream = contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("保存先を開けません")

                outputStream.use {
                    it.write(jsonText.toByteArray(Charsets.UTF_8))
                }

                showToast("JSONバックアップを保存しました")
            } catch (e: Exception) {
                showToast("JSONの保存に失敗しました")
            }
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

        webView.webChromeClient = object : WebChromeClient() {

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {

                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback

                try {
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

        loadApp(null, null)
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

    // URLの処理
    private fun handleUrl(url: String): Boolean {

        if (url.startsWith("intent://", true)) {
            return openIntentUrl(url)
        }

        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase() ?: return false

        if (scheme == "http" || scheme == "https") {
            return false
        }

        if (
            scheme == "file" ||
            scheme == "about" ||
            scheme == "javascript" ||
            scheme == "data"
        ) {
            return false
        }

        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            showToast("このリンクを開けませんでした")
        }

        return true
    }

    // 既存のWebサイト用intent://処理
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
                val fallbackUrl =
                    intent.getStringExtra("browser_fallback_url")

                if (!fallbackUrl.isNullOrBlank()) {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse(fallbackUrl)
                        )
                    )
                } else {
                    showToast("指定されたブラウザを起動できませんでした")
                }
                return true
            }

        } catch (e: Exception) {
            showToast("リンクを開けませんでした")
            return true
        }
    }

    // Androidのファイル名を取得
    private fun getDisplayName(uri: Uri): String {
        var name = "unknown.html"

        try {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(
                        OpenableColumns.DISPLAY_NAME
                    )
                    if (index >= 0) {
                        name = cursor.getString(index) ?: name
                    }
                }
            }
        } catch (_: Exception) {
        }

        return name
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

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null || intent.action != Intent.ACTION_SEND) return
        if (intent.type != "text/plain") return

        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val title = intent.getStringExtra(Intent.EXTRA_SUBJECT)

        val url = Regex("(https?://\\S+|file:///\\S+)")
            .find(text)?.value ?: text

        loadApp(url, title)
    }

    // HTMLから呼び出す機能
    inner class Bridge {

        // HTMLファイル選択画面を開く
        @JavascriptInterface
        fun pickHtmlFile() {
            runOnUiThread {
                try {
                    htmlPickerLauncher.launch(
                        arrayOf("*/*")
                    )
                } catch (e: Exception) {
                    showToast("ファイル選択画面を開けませんでした")
                }
            }
        }

        // JSONバックアップをAndroid標準画面で保存
        @JavascriptInterface
        fun saveJsonBackup(jsonText: String, fileName: String) {
            runOnUiThread {
                pendingJsonText = jsonText

                try {
                    jsonExportLauncher.launch(fileName)
                } catch (e: Exception) {
                    pendingJsonText = null
                    showToast("保存画面を開けませんでした")
                }
            }
        }

        // 選択済みHTMLファイルをブラウザへ渡す
        @JavascriptInterface
        fun openLocalFile(uriText: String, pkg: String) {
            runOnUiThread {
                try {
                    val uri = Uri.parse(uriText)

                    val intent = Intent(
                        Intent.ACTION_VIEW
                    ).apply {
                        setDataAndType(uri, "text/html")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        clipData = ClipData.newUri(
                            contentResolver,
                            "HTMLファイル",
                            uri
                        )

                        if (pkg.isNotBlank()) {
                            setPackage(pkg)
                        }
                    }

                    try {
                        startActivity(intent)

                    } catch (e: ActivityNotFoundException) {

                        // 指定ブラウザで開けない場合は
                        // Androidの既定アプリに渡す
                        val fallbackIntent = Intent(
                            Intent.ACTION_VIEW
                        ).apply {
                            setDataAndType(uri, "text/html")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            clipData = ClipData.newUri(
                                contentResolver,
                                "HTMLファイル",
                                uri
                            )
                        }

                        startActivity(fallbackIntent)
                    }

                } catch (e: Exception) {
                    showToast("HTMLファイルを開けませんでした: " + e.message)
                }
            }
        }

        // 既存の外部アプリ起動機能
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
