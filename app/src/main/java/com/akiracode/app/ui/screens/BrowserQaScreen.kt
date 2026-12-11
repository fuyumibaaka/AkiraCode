package com.akiracode.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.akiracode.app.tools.BrowserController
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.launch

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserQaScreen(
    browserController: BrowserController
) {
    val scope = rememberCoroutineScope()
    val currentUrl by browserController.currentUrl.collectAsState()
    val consoleLogs by browserController.consoleLogs.collectAsState()
    var urlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    var captureStatus by remember { mutableStateOf("") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { browserController.detachWebView(it) }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // URL bar + screenshot QA action
        Surface(color = AkiraSurface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("http://127.0.0.1:3000 atau URL") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    scope.launch { browserController.navigate(urlInput) }
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Go", tint = AkiraAccent)
                }
                IconButton(onClick = { webViewRef?.reload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload")
                }
                IconButton(onClick = {
                    scope.launch {
                        val res = browserController.captureScreenshot()
                        captureStatus = res.fold(
                            onSuccess = { "Screenshot: ${it.name}" },
                            onFailure = { "Error: ${it.message}" }
                        )
                    }
                }) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Screenshot", tint = AkiraAccent)
                }
            }
        }

        if (captureStatus.isNotBlank()) {
            Text(
                text = captureStatus,
                style = MaterialTheme.typography.bodySmall,
                color = AkiraTextSecondary,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }

        // Embedded Android WebView controlled by both user and AI agent
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) browserController.onUrlChanged(url)
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                            if (cm != null) {
                                browserController.appendConsoleLog("[${cm.messageLevel()}] ${cm.message()}")
                            }
                            return super.onConsoleMessage(cm)
                        }
                    }
                    webViewRef = this
                    browserController.attachWebView(this)
                    if (currentUrl != "about:blank") loadUrl(currentUrl)
                }
            }
        )

        // Console log tray
        Surface(
            color = AkiraSurface,
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp)
            ) {
                Text("Console Logs (${consoleLogs.size})", style = MaterialTheme.typography.labelSmall, color = AkiraAccent)
                consoleLogs.takeLast(20).forEach { line ->
                    Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = AkiraTextSecondary)
                }
            }
        }
    }
}
