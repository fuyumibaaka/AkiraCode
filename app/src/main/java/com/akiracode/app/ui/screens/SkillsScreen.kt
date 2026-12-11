package com.akiracode.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.akiracode.app.skills.SkillManager
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.launch

@Composable
fun SkillsScreen(
    skillManager: SkillManager,
    workspacePath: String
) {
    val scope = rememberCoroutineScope()
    val skills by skillManager.skills.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    LaunchedEffect(workspacePath) {
        skillManager.reload(workspacePath)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(Modifier.weight(1f)) {
                Text("Skills (${skills.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Format SKILL.md · Otomatis disuntikkan ke prompt agen",
                    style = MaterialTheme.typography.bodySmall,
                    color = AkiraTextSecondary
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { showImportDialog = true }) {
                    Icon(Icons.Default.CloudDownload, contentDescription = null)
                    Text(" URL")
                }
                Button(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" Baru")
                }
            }
        }

        if (feedback.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(feedback, style = MaterialTheme.typography.bodySmall, color = AkiraGreen)
        }

        Spacer(Modifier.height(10.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(skills, key = { it.id }) { skill ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = AkiraSurface),
                    border = BorderStroke(1.dp, AkiraBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${skill.name} · ${skill.scope.name}", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = skill.description.ifBlank { skill.filePath },
                                style = MaterialTheme.typography.bodySmall,
                                color = AkiraTextSecondary,
                                maxLines = 3
                            )
                        }
                        Switch(
                            checked = skill.enabled,
                            onCheckedChange = { skillManager.toggleSkill(skill.id, it) }
                        )
                        IconButton(onClick = { skillManager.deleteSkill(skill) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Hapus", tint = AkiraTextSecondary)
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var url by remember { mutableStateOf("") }
        var customName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Pasang Skill dari URL / GitHub") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL GitHub repo atau raw SKILL.md") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Nama skill (opsional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val targetUrl = url.trim()
                    showImportDialog = false
                    if (targetUrl.isNotBlank()) {
                        scope.launch {
                            val res = skillManager.importFromUrl(targetUrl, customName)
                            feedback = res.fold(
                                onSuccess = { "Skill '${it.name}' berhasil dipasang." },
                                onFailure = { "Gagal pasang skill: ${it.message}" }
                            )
                        }
                    }
                }) { Text("Pasang") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Buat Skill Baru (SKILL.md)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama skill") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Deskripsi singkat") })
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Instruksi Markdown") }, minLines = 4)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val res = skillManager.createSkill(name, desc, body)
                    feedback = res.fold(
                        onSuccess = { "Skill '${it.name}' dibuat." },
                        onFailure = { "Error: ${it.message}" }
                    )
                    showCreateDialog = false
                }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Batal") }
            }
        )
    }
}
