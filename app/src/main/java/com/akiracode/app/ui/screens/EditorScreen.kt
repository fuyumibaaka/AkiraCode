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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.akiracode.app.tools.FileTools
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import java.io.File

@Composable
fun EditorScreen(
    workspacePath: String,
    onSendFileToAgent: (path: String, content: String) -> Unit
) {
    var currentDir by remember(workspacePath) { mutableStateOf(File(workspacePath).apply { mkdirs() }) }
    var openFile by remember { mutableStateOf<File?>(null) }
    var editorText by remember { mutableStateOf("") }
    var originalText by remember { mutableStateOf("") }
    var showDiff by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var showNewFileDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (openFile == null) {
            // File Explorer Mode
            Surface(color = AkiraSurface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentDir.parentFile != null) {
                        IconButton(onClick = { currentDir.parentFile?.let { currentDir = it } }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Naik folder")
                        }
                    }
                    Text(
                        text = currentDir.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = AkiraTextSecondary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1
                    )
                    IconButton(onClick = { showNewFileDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "File Baru", tint = AkiraAccent)
                    }
                }
            }

            val entries = remember(currentDir, statusMsg) {
                currentDir.listFiles()
                    ?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
                    .orEmpty()
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(entries, key = { it.absolutePath }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = AkiraSurface),
                        border = BorderStroke(1.dp, AkiraBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (item.isDirectory) {
                                    currentDir = item
                                } else {
                                    val content = runCatching { item.readText() }.getOrElse { "(binary file)" }
                                    openFile = item
                                    editorText = content
                                    originalText = content
                                    showDiff = false
                                    statusMsg = ""
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (item.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                                contentDescription = null,
                                tint = if (item.isDirectory) AkiraAccent else AkiraTextSecondary
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.name, fontWeight = FontWeight.Medium)
                                if (item.isFile) {
                                    Text("${item.length()} B", style = MaterialTheme.typography.bodySmall, color = AkiraTextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Code Editor + Diff Mode
            val file = openFile!!
            Surface(color = AkiraSurface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { openFile = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        if (statusMsg.isNotBlank()) {
                            Text(statusMsg, style = MaterialTheme.typography.bodySmall, color = AkiraGreen)
                        }
                    }
                    TextButton(onClick = { showDiff = !showDiff }) {
                        Text(if (showDiff) "Edit" else "Diff")
                    }
                    IconButton(onClick = {
                        file.writeText(editorText)
                        originalText = editorText
                        statusMsg = "Tersimpan"
                    }) {
                        Icon(Icons.Default.Save, contentDescription = "Simpan", tint = AkiraGreen)
                    }
                    IconButton(onClick = { onSendFileToAgent(file.absolutePath, editorText) }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Kirim ke Agen", tint = AkiraAccent)
                    }
                }
            }

            if (showDiff) {
                val diffText = remember(originalText, editorText) {
                    FileTools.unifiedDiff(file.name, originalText, editorText)
                }
                OutlinedTextField(
                    value = diffText,
                    onValueChange = {},
                    readOnly = true,
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                )
            } else {
                OutlinedTextField(
                    value = editorText,
                    onValueChange = { editorText = it },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp)
                )
            }
        }
    }

    if (showNewFileDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("File Baru") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama file (misal main.py)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        val f = File(currentDir, name.trim())
                        f.parentFile?.mkdirs()
                        if (!f.exists()) f.writeText("")
                        openFile = f
                        editorText = ""
                        originalText = ""
                        statusMsg = "File dibuat"
                    }
                    showNewFileDialog = false
                }) { Text("Buat") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Batal") }
            }
        )
    }
}
