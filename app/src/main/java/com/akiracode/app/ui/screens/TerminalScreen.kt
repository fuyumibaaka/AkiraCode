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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.akiracode.app.runtime.BootstrapManager
import com.akiracode.app.runtime.ShellExecutor
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.launch

@Composable
fun TerminalScreen(
    shellExecutor: ShellExecutor,
    bootstrapManager: BootstrapManager,
    workspacePath: String
) {
    val scope = rememberCoroutineScope()
    val bootstrapState by bootstrapManager.state.collectAsState()
    var cmdInput by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var outputLog by remember {
        mutableStateOf("AkiraCode Terminal · cwd=$workspacePath\nKetik perintah shell (misal: ls -la, uname -a, pkg install git).\n")
    }
    val scrollState = rememberScrollState()

    Column(modifier = Modifier.fillMaxSize()) {
        // Bootstrap banner
        Surface(color = AkiraSurface) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = bootstrapState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (bootstrapState.installed) AkiraGreen else AkiraTextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!bootstrapState.installed && !bootstrapState.installing) {
                        Button(onClick = {
                            scope.launch {
                                val res = bootstrapManager.installBootstrap()
                                outputLog += "\n[bootstrap] ${res.getOrElse { it.message }}\n"
                            }
                        }) {
                            Text("Install Userspace")
                        }
                    }
                    IconButton(onClick = { outputLog = "" }) {
                        Icon(Icons.Default.ClearAll, contentDescription = "Clear")
                    }
                }
                if (bootstrapState.installing) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { bootstrapState.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Terminal output console
        Surface(
            color = AkiraSurface,
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(8.dp)
        ) {
            Text(
                text = outputLog,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(10.dp)
            )
        }

        // Command input bar
        Surface(color = AkiraSurface) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = cmdInput,
                    onValueChange = { cmdInput = it },
                    placeholder = { Text("$ perintah shell...") },
                    singleLine = true,
                    enabled = !running,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    enabled = !running && cmdInput.isNotBlank(),
                    onClick = {
                        val cmd = cmdInput.trim()
                        cmdInput = ""
                        running = true
                        outputLog += "\n$ $cmd\n"
                        scope.launch {
                            val res = shellExecutor.run(cmd, cwd = workspacePath)
                            outputLog += res.combinedOutput() + "\n[exit ${res.exitCode}]\n"
                            running = false
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Run", tint = AkiraAccent)
                }
            }
        }
    }
}
