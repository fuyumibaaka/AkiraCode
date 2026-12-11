package com.akiracode.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.akiracode.app.AkiraApp
import com.akiracode.app.data.AgentSessionEntity
import com.akiracode.app.data.AgentStatus
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBg
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraRed
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.launch

@Composable
fun AgentManagerScreen(
    app: AkiraApp,
    sessions: List<AgentSessionEntity>,
    defaultWorkspace: String,
    onOpenSession: (String) -> Unit,
    onCreateSession: (title: String, workspace: String, modelOverride: String?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val profile by app.providerStore.profile.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = AkiraBg,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = AkiraAccent
            ) {
                Icon(Icons.Default.Add, contentDescription = "Agen Baru")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(12.dp)
        ) {
            Text(
                text = "Agent Manager (${sessions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Jalankan dan pantau beberapa agen AI secara paralel. Mode global: ${profile.routingMode.name}",
                style = MaterialTheme.typography.bodySmall,
                color = AkiraTextSecondary
            )
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(sessions, key = { it.id }) { session ->
                    val statusColor = when (session.status) {
                        AgentStatus.RUNNING.name -> AkiraGreen
                        AgentStatus.ERROR.name -> AkiraRed
                        else -> AkiraTextSecondary
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AkiraSurface),
                        border = BorderStroke(1.dp, AkiraBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSession(session.id) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(session.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${session.status} · ${session.statusDetail.ifBlank { session.workspacePath }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = statusColor,
                                    maxLines = 2
                                )
                                if (!session.modelOverride.isNullOrBlank()) {
                                    AssistChip(
                                        onClick = {},
                                        label = { Text("Override: ${session.modelOverride}") }
                                    )
                                }
                            }
                            if (session.status == AgentStatus.RUNNING.name) {
                                IconButton(onClick = { app.agentSupervisor.stopAgent(session.id) }) {
                                    Icon(Icons.Default.Stop, contentDescription = "Stop", tint = AkiraRed)
                                }
                            }
                            IconButton(onClick = {
                                scope.launch { app.database.sessionDao().deleteById(session.id) }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = AkiraTextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var title by remember { mutableStateOf("Agent ${sessions.size + 1}") }
        var workspace by remember { mutableStateOf(defaultWorkspace) }
        var modelOverride by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Buat Agen Baru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Nama Agen") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = workspace,
                        onValueChange = { workspace = it },
                        label = { Text("Folder Workspace") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = modelOverride,
                        onValueChange = { modelOverride = it },
                        label = { Text("Model Override (kosong = ikut Settings)") },
                        singleLine = true
                    )
                    if (profile.cachedModels.isNotEmpty()) {
                        Text(
                            text = "Contoh model tersedia: ${profile.cachedModels.take(3).joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AkiraTextSecondary
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCreateSession(title, workspace, modelOverride.ifBlank { null })
                    showCreateDialog = false
                }) {
                    Text("Buat")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Batal")
                }
            }
        )
    }
}
