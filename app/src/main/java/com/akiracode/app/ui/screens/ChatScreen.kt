package com.akiracode.app.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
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
import com.akiracode.app.engine.AgentActivityPhase
import com.akiracode.app.engine.AgentActivityState
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraAmber
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraRed
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraSurfaceElevated
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import java.util.Locale

@Composable
fun ChatScreen(
    app: AkiraApp,
    session: AgentSessionEntity,
    onBackToManager: () -> Unit
) {
    val context = LocalContext.current
    val messages by app.database.messageDao().observeBySession(session.id).collectAsState(initial = emptyList())
    val streamBuffers by app.agentSupervisor.streamingBuffers.collectAsState()
    val activities by app.agentSupervisor.agentActivity.collectAsState()
    val liveStream = streamBuffers[session.id].orEmpty()
    val activity = activities[session.id]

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

    LaunchedEffect(messages.size, liveStream.length, activity?.phase, activity?.label) {
        val visibleCount = messages.count { it.role != "tool" }
        val targetIdx = visibleCount + (if (liveStream.isNotBlank()) 1 else 0) + (if (activity != null) 1 else 0)
        if (targetIdx > 0) {
            listState.animateScrollToItem(targetIdx.coerceAtLeast(0))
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
                            Text("AkiraCode", style = MaterialTheme.typography.labelSmall, color = AkiraAccent)
                            Spacer(Modifier.height(4.dp))
                            Text(liveStream)
                        }
                    }
                }
            }
            if (activity != null) {
                item {
                    AgentActivityIndicator(activity = activity)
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
private fun AgentActivityIndicator(activity: AgentActivityState) {
    val transition = rememberInfiniteTransition(label = "akira_activity")
    val pulseScale by transition.animateFloat(
        initialValue = 0.75f,
        targetValue = 1.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    var nowMs by remember(activity.startedAtMs) { mutableLongStateOf(System.currentTimeMillis()) }
    var dotStep by remember { mutableStateOf(0) }
    var showReasoning by remember { mutableStateOf(false) }

    LaunchedEffect(activity.startedAtMs) {
        while (true) {
            delay(300)
            nowMs = System.currentTimeMillis()
            dotStep = (dotStep + 1) % 4
        }
    }

    val dots = ".".repeat(dotStep)
    val elapsedSec = ((nowMs - activity.startedAtMs).coerceAtLeast(0L)) / 1000.0
    val phaseColor = when (activity.phase) {
        AgentActivityPhase.THINKING -> AkiraAmber
        AgentActivityPhase.WORKING -> AkiraAccent
        AgentActivityPhase.TOOL -> AkiraGreen
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = AkiraSurfaceElevated),
        border = BorderStroke(1.dp, phaseColor.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = activity.reasoningText.isNotBlank()) {
                showReasoning = !showReasoning
            }
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .scale(pulseScale)
                        .alpha(pulseAlpha)
                        .background(phaseColor, CircleShape)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "${activity.label}$dots",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = phaseColor,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format(Locale.US, "%.1fs", elapsedSec),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = AkiraTextSecondary
                )
                if (activity.reasoningText.isNotBlank()) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = if (showReasoning) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle Thinking",
                        tint = AkiraTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (showReasoning && activity.reasoningText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = activity.reasoningText.takeLast(1200),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = AkiraTextSecondary
                )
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
