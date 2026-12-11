package com.akiracode.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akiracode.app.AkiraApp
import com.akiracode.app.data.ArtifactEntity
import com.akiracode.app.data.ArtifactType
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraSurfaceElevated
import com.akiracode.app.ui.theme.AkiraTextSecondary
import java.io.File

@Composable
fun ArtifactsScreen(
    app: AkiraApp,
    sessionIdFilter: String?
) {
    val artifactsFlow = remember(sessionIdFilter) {
        if (sessionIdFilter != null) app.database.artifactDao().observeBySession(sessionIdFilter)
        else app.database.artifactDao().observeAll()
    }
    val artifacts by artifactsFlow.collectAsState(initial = emptyList())
    var selected by remember { mutableStateOf<ArtifactEntity?>(null) }

    if (selected == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Text("Artifacts (${artifacts.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Bukti kerja agen (rencana, diff, screenshot QA). Buka artifact untuk meninggalkan komentar revisi.",
                style = MaterialTheme.typography.bodySmall,
                color = AkiraTextSecondary
            )
            Spacer(Modifier.height(10.dp))

            if (artifacts.isEmpty()) {
                Text("Belum ada artifact.", color = AkiraTextSecondary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(artifacts, key = { it.id }) { art ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = AkiraSurface),
                            border = BorderStroke(1.dp, AkiraBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selected = art }
                        ) {
                            Column(Modifier.padding(12.dp)) {
                                Text(art.type, style = MaterialTheme.typography.labelSmall, color = AkiraAccent)
                                Text(art.title, fontWeight = FontWeight.SemiBold)
                                if (art.summary.isNotBlank()) {
                                    Text(art.summary, style = MaterialTheme.typography.bodySmall, color = AkiraTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        val art = selected!!
        val comments by app.database.artifactCommentDao().observeByArtifact(art.id).collectAsState(initial = emptyList())
        var commentInput by remember { mutableStateOf("") }

        Column(modifier = Modifier.fillMaxSize()) {
            Surface(color = AkiraSurface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selected = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(art.title, fontWeight = FontWeight.SemiBold)
                        Text(art.type, style = MaterialTheme.typography.labelSmall, color = AkiraAccent)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (art.type == ArtifactType.SCREENSHOT.name) {
                    val bmp = remember(art.content) {
                        val f = File(art.content)
                        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = art.title,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Text("Screenshot tidak ditemukan: ${art.content}", color = AkiraTextSecondary)
                    }
                } else {
                    Surface(
                        color = AkiraSurface,
                        border = BorderStroke(1.dp, AkiraBorder),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = art.content,
                            fontFamily = if (art.type == ArtifactType.DIFF.name) FontFamily.Monospace else FontFamily.Default,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                if (comments.isNotEmpty()) {
                    Text("Komentar Revisi (${comments.size})", fontWeight = FontWeight.SemiBold)
                    comments.forEach { c ->
                        Surface(
                            color = AkiraSurfaceElevated,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(8.dp)) {
                                Text("Revisi diminta", style = MaterialTheme.typography.labelSmall, color = AkiraGreen)
                                Text(c.comment)
                            }
                        }
                    }
                }
            }

            // Inline comment box -> triggers agent revision automatically
            Surface(color = AkiraSurface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = commentInput,
                        onValueChange = { commentInput = it },
                        placeholder = { Text("Tulis komentar agar agen merevisi...") },
                        modifier = Modifier.weight(1f),
                        maxLines = 3
                    )
                    IconButton(onClick = {
                        val txt = commentInput.trim()
                        if (txt.isNotBlank()) {
                            commentInput = ""
                            app.agentSupervisor.submitArtifactComment(art.id, txt)
                        }
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Kirim Revisi", tint = AkiraAccent)
                    }
                }
            }
        }
    }
}
