package com.akiracode.app.tools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

/**
 * Persistent WebView controller that stays alive even when the user switches away from the QA Web tab.
 * Agents can navigate, evaluate JS, click, type, read console logs, and capture screenshots in the background.
 */
class BrowserController(private val context: Context) {

    @Volatile
    private var persistentWebView: WebView? = null

    @Volatile
    private var pageLoadSignal: CompletableDeferred<Unit>? = null

    private val _currentUrl = MutableStateFlow("about:blank")
    val currentUrl: StateFlow<String> = _currentUrl.asStateFlow()

    private val _consoleLogs = MutableStateFlow<List<String>>(emptyList())
    val consoleLogs: StateFlow<List<String>> = _consoleLogs.asStateFlow()

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(): WebView {
        persistentWebView?.let { return it }
        val wv = WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!url.isNullOrBlank()) _currentUrl.value = url
                    pageLoadSignal?.complete(Unit)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                    if (cm != null) {
                        appendConsoleLog("[${cm.messageLevel()}] ${cm.message()} (${cm.sourceId()}:${cm.lineNumber()})")
                    }
                    return super.onConsoleMessage(cm)
                }
            }
        }
        ensureOffscreenLayout(wv)
        persistentWebView = wv
        return wv
    }

    /**
     * Attaches the persistent WebView into a visible container when QA Web tab is open.
     */
    fun attachToContainer(container: ViewGroup) {
        val wv = getOrCreateWebView()
        (wv.parent as? ViewGroup)?.removeView(wv)
        container.removeAllViews()
        container.addView(
            wv,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
    }

    /**
     * Detaches from UI container without destroying the WebView so background agent QA keeps working.
     */
    fun detachFromContainer(container: ViewGroup) {
        val wv = persistentWebView ?: return
        if (wv.parent === container) {
            container.removeView(wv)
            ensureOffscreenLayout(wv)
        }
    }

    private fun ensureOffscreenLayout(wv: WebView) {
        if (wv.width <= 0 || wv.height <= 0) {
            val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            wv.measure(wSpec, hSpec)
            wv.layout(0, 0, 1080, 1920)
        }
    }

    fun appendConsoleLog(entry: String) {
        _consoleLogs.value = (_consoleLogs.value + entry).takeLast(120)
    }

    fun clearConsoleLogs() {
        _consoleLogs.value = emptyList()
    }

    suspend fun reload() = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView()
        clearConsoleLogs()
        wv.clearCache(true)
        wv.reload()
    }

    suspend fun navigate(url: String): String = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView()
        val normalized = if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("file://")) {
            url
        } else {
            "https://$url"
        }
        clearConsoleLogs()
        wv.clearCache(true)
        val signal = CompletableDeferred<Unit>()
        pageLoadSignal = signal
        _currentUrl.value = normalized
        wv.loadUrl(normalized)

        val finished = withTimeoutOrNull(8_000L) { signal.await() } != null
        val errCount = _consoleLogs.value.count { it.startsWith("[ERROR]") }
        if (finished) {
            "Loaded $normalized (console errors: $errCount)"
        } else {
            "Navigated to $normalized (still loading after 8s, console errors: $errCount)"
        }
    }

    suspend fun evalJs(script: String): String = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView()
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
                val wv = getOrCreateWebView()
                ensureOffscreenLayout(wv)
                val w = wv.width.coerceAtLeast(1080)
                val h = wv.height.coerceAtLeast(1920)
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
