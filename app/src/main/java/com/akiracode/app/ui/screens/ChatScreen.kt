package com.akiracode.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akiracode.app.AkiraApp
import com.akiracode.app.data.AgentSessionEntity
import com.akiracode.app.data.AgentStatus
import com.akiracode.app.data.ChatMessageEntity
import com.akiracode.app.data.FileAttachment
import com.akiracode.app.data.ToolCallRecord
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraRed
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraSurfaceElevated
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.serialization.json.Json

@Composable
fun ChatScreen(
    app: AkiraApp,
    session: AgentSessionEntity,
    onBackToManager: () -> Unit
) {
    val context = LocalContext.current
    val messages by app.database.messageDao().observeBySession(session.id).collectAsState(initial = emptyList())
    val streamBuffers by app.agentSupervisor.streamingBuffers.collectAsState()
    val liveStream = streamBuffers[session.id].orEmpty()

    var input by remember { mutableStateOf("") }
    val pendingAttachments = remember { mutableStateListOf<FileAttachment>() }
    val listState = rememberLazyListState()
    val json = remember { Json { ignoreUnknownKeys = true } }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val cr = context.contentResolver
                val mime = cr.getType(uri) ?: "application/octet-stream"
                var fileName = "attachment"
                cr.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) fileName = cursor.getString(idx)
                }
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                val isImage = mime.startsWith("image/")
                val attachment = if (isImage) {
                    FileAttachment(
                        name = fileName,
                        path = uri.toString(),
                        mimeType = mime,
                        isImage = true,
                        base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP)
                    )
                } else {
                    FileAttachment(
                        name = fileName,
                        path = uri.toString(),
                        mimeType = mime,
                        isImage = false,
                        textContent = bytes.decodeToString().take(24_000)
                    )
                }
                pendingAttachments.add(attachment)
            }
        }
    }

    LaunchedEffect(messages.size, liveStream.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem((messages.size - 1).coerceAtLeast(0))
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Sub-header showing active session status & back button to Agent Manager
        Surface(color = AkiraSurface, tonalElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackToManager) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Agent Manager")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(session.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(
                        text = "${session.status} · ${session.statusDetail.ifBlank { session.workspacePath }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (session.status == AgentStatus.RUNNING.name) AkiraGreen else AkiraTextSecondary,
                        maxLines = 1
                    )
                }
                if (session.status == AgentStatus.RUNNING.name) {
                    IconButton(onClick = { app.agentSupervisor.stopAgent(session.id) }) {
                        Icon(Icons.Default.Stop, contentDescription = "Stop Agent", tint = AkiraRed)
                    }
                }
            }
        }

        // Messages list
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }
            items(messages.filter { it.role != "tool" }, key = { it.id }) { msg ->
                MessageBubble(msg = msg, json = json)
            }
            if (liveStream.isNotBlank()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AkiraSurface),
                        border = BorderStroke(1.dp, AkiraAccent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text("AkiraCode (streaming...)", style = MaterialTheme.typography.labelSmall, color = AkiraAccent)
                            Spacer(Modifier.height(4.dp))
                            Text(liveStream)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        // Pending file attachments chips
        if (pendingAttachments.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                pendingAttachments.forEach { att ->
                    AssistChip(
                        onClick = { pendingAttachments.remove(att) },
                        label = { Text(att.name) },
                        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Remove") }
                    )
                }
            }
        }

        // Input bar
        Surface(color = AkiraSurface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Default.AttachFile, contentDescription = "Lampirkan File")
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Perintah untuk agen...") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4
                )
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = {
                        val txt = input.trim()
                        val atts = pendingAttachments.toList()
                        if (txt.isNotBlank() || atts.isNotEmpty()) {
                            input = ""
                            pendingAttachments.clear()
                            app.agentSupervisor.sendUserMessage(session.id, txt, atts)
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Kirim", tint = AkiraAccent)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessageEntity, json: Json) {
    val isUser = msg.role == "user"
    val bg = if (isUser) AkiraSurfaceElevated else AkiraSurface
    val border = if (isUser) AkiraAccent.copy(alpha = 0.4f) else AkiraBorder

    Card(
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(10.dp)) {
            val header = if (isUser) "Anda" else "AkiraCode ${msg.modelUsed?.let { "· $it" }.orEmpty()}"
            Text(header, style = MaterialTheme.typography.labelSmall, color = if (isUser) AkiraAccent else AkiraGreen)
            if (msg.content.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(msg.content)
            }

            // Render tool call cards cleanly
            val calls = remember(msg.toolCallsJson) {
                msg.toolCallsJson?.let {
                    runCatching { json.decodeFromString<List<ToolCallRecord>>(it) }.getOrNull()
                }.orEmpty()
            }
            calls.forEach { tc ->
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = AkiraSurfaceElevated,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, if (tc.isError) AkiraRed else AkiraBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Text(
                            text = "Tool: ${tc.name}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tc.isError) AkiraRed else AkiraAccent
                        )
                        Text(
                            text = tc.argumentsJson.take(180),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = AkiraTextSecondary
                        )
                        if (tc.result.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = tc.result.take(400),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}
