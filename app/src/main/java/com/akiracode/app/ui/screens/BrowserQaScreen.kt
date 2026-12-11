package com.akiracode.app.ui.screens

import android.widget.FrameLayout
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
import androidx.compose.material.icons.filled.ClearAll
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

@Composable
fun BrowserQaScreen(
    browserController: BrowserController
) {
    val scope = rememberCoroutineScope()
    val currentUrl by browserController.currentUrl.collectAsState()
    val consoleLogs by browserController.consoleLogs.collectAsState()
    var urlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    var captureStatus by remember { mutableStateOf("") }
    var containerRef by remember { mutableStateOf<FrameLayout?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            containerRef?.let { browserController.detachFromContainer(it) }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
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
                    placeholder = { Text("http://127.0.0.1:8080 atau URL") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    scope.launch { browserController.navigate(urlInput) }
                }) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Go", tint = AkiraAccent)
                }
                IconButton(onClick = {
                    scope.launch { browserController.reload() }
                }) {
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

        // Hosts the persistent WebView when visible; leaving this tab keeps the WebView alive in background
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                FrameLayout(ctx).also { frame ->
                    containerRef = frame
                    browserController.attachToContainer(frame)
                }
            },
            update = { frame ->
                if (frame.childCount == 0) {
                    browserController.attachToContainer(frame)
                }
            }
        )

        Surface(
            color = AkiraSurface,
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier
                .fillMaxWidth()
                .height(115.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Console Logs (${consoleLogs.size})",
                        style = MaterialTheme.typography.labelSmall,
                        color = AkiraAccent,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { browserController.clearConsoleLogs() }) {
                        Icon(Icons.Default.ClearAll, contentDescription = "Clear logs")
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                ) {
                    consoleLogs.takeLast(25).forEach { line ->
                        Text(line, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = AkiraTextSecondary)
                    }
                }
            }
        }
    }
}
