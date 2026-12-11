package com.akiracode.app.tools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * Shared controller bridging the live Android WebView QA screen and the AI Agent tools.
 */
class BrowserController(private val context: Context) {

    @Volatile
    private var webView: WebView? = null

    private val _currentUrl = MutableStateFlow("about:blank")
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    private val _consoleLogs = MutableStateFlow<List<String>>(emptyList())
    val consoleLogs: StateFlow<List<String>> = _consoleLogs.asStateFlow()

    fun attachWebView(view: WebView) {
        webView = view
    }

    fun detachWebView(view: WebView) {
        if (webView === view) webView = null
    }

    fun onUrlChanged(url: String) {
        _currentUrl.value = url
    }

    fun appendConsoleLog(entry: String) {
        _consoleLogs.value = (_consoleLogs.value + entry).takeLast(120)
    }

    fun clearConsoleLogs() {
        _consoleLogs.value = emptyList()
    }

    suspend fun navigate(url: String): String = withContext(Dispatchers.Main) {
        val wv = webView ?: return@withContext "Error: Buka tab Browser QA terlebih dahulu agar WebView aktif."
        val normalized = if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
            url
        } else {
            "https://$url"
        }
        _currentUrl.value = normalized
        wv.loadUrl(normalized)
        "Navigated WebView to $normalized"
    }

    suspend fun evalJs(script: String): String = withContext(Dispatchers.Main) {
        val wv = webView ?: return@withContext "Error: WebView belum aktif (buka tab Browser QA)."
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(script) { value ->
                if (cont.isActive) cont.resume(value ?: "null")
            }
        }
    }

    suspend fun clickSelector(cssSelector: String): String {
        val safe = cssSelector.replace("\\", "\\\\").replace("'", "\\'")
        val js = """
            (function() {
              const el = document.querySelector('$safe');
              if (!el) return 'NOT_FOUND';
              el.scrollIntoView({block:'center'});
              el.click();
              return 'CLICKED:' + (el.tagName || '');
            })();
        """.trimIndent()
        return evalJs(js)
    }

    suspend fun typeSelector(cssSelector: String, text: String): String {
        val safeSel = cssSelector.replace("\\", "\\\\").replace("'", "\\'")
        val safeTxt = text.replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n")
        val js = """
            (function() {
              const el = document.querySelector('$safeSel');
              if (!el) return 'NOT_FOUND';
              el.focus();
              el.value = '$safeTxt';
              el.dispatchEvent(new Event('input', {bubbles:true}));
              el.dispatchEvent(new Event('change', {bubbles:true}));
              return 'TYPED:' + el.value.length;
            })();
        """.trimIndent()
        return evalJs(js)
    }

    suspend fun captureScreenshot(fileName: String = "qa_${System.currentTimeMillis()}.png"): Result<File> =
        withContext(Dispatchers.Main) {
            runCatching {
                val wv = webView ?: error("WebView belum aktif (buka tab Browser QA).")
                val w = wv.width.coerceAtLeast(1)
                val h = wv.height.coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                wv.draw(canvas)

                val outDir = File(context.filesDir, "artifacts/screenshots").apply { mkdirs() }
                val outFile = File(outDir, fileName)
                withContext(Dispatchers.IO) {
                    FileOutputStream(outFile).use { fos ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 92, fos)
                    }
                    bitmap.recycle()
                }
                outFile
            }
        }
}
