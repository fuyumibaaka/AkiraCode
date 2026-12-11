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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.akiracode.app.AkiraApp
import com.akiracode.app.data.RoutingMode
import com.akiracode.app.ui.theme.AkiraAccent
import com.akiracode.app.ui.theme.AkiraBorder
import com.akiracode.app.ui.theme.AkiraGreen
import com.akiracode.app.ui.theme.AkiraSurface
import com.akiracode.app.ui.theme.AkiraTextSecondary
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    app: AkiraApp,
    onRequestAllFilesAccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val profile by app.providerStore.profile.collectAsState()
    val bootstrapState by app.bootstrapManager.state.collectAsState()

    var baseUrl by remember(profile.baseUrl) { mutableStateOf(profile.baseUrl) }
    var apiKey by remember(profile.apiKey) { mutableStateOf(profile.apiKey) }
    var selectedModel by remember(profile.defaultModel) { mutableStateOf(profile.defaultModel) }
    var modelFilter by remember { mutableStateOf("") }
    var loadingModels by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }

    var codingModel by remember(profile.codingModel) { mutableStateOf(profile.codingModel) }
    var planningModel by remember(profile.planningModel) { mutableStateOf(profile.planningModel) }
    var fastModel by remember(profile.fastModel) { mutableStateOf(profile.fastModel) }
    var visionModel by remember(profile.visionModel) { mutableStateOf(profile.visionModel) }
    var maxTokensInput by remember(profile.maxTokens) { mutableStateOf(profile.maxTokens.toString()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Provider API & Auto-Load Models", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        Card(
            colors = CardDefaults.cardColors(containerColor = AkiraSurface),
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("Base URL (OpenAI-compatible)") },
                    placeholder = { Text("https://api.openai.com/v1") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !loadingModels,
                        onClick = {
                            loadingModels = true
                            statusMsg = "Memuat daftar model dari $baseUrl/models..."
                            scope.launch {
                                val res = app.llmClient.fetchModels(baseUrl, apiKey)
                                loadingModels = false
                                res.onSuccess { models ->
                                    val chosen = selectedModel.ifBlank { models.firstOrNull().orEmpty() }
                                    selectedModel = chosen
                                    app.providerStore.updateProfile {
                                        it.copy(
                                            baseUrl = baseUrl.trim(),
                                            apiKey = apiKey.trim(),
                                            cachedModels = models,
                                            defaultModel = chosen
                                        )
                                    }
                                    statusMsg = "Berhasil memuat ${models.size} model."
                                }.onFailure { err ->
                                    statusMsg = "Gagal load model: ${err.message}"
                                }
                            }
                        }
                    ) {
                        Text(if (loadingModels) "Loading..." else "Auto-Load Models")
                    }

                    OutlinedButton(onClick = {
                        val parsedMax = maxTokensInput.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
                        maxTokensInput = parsedMax.toString()
                        app.providerStore.updateProfile {
                            it.copy(
                                baseUrl = baseUrl.trim(),
                                apiKey = apiKey.trim(),
                                defaultModel = selectedModel.trim(),
                                codingModel = codingModel.trim(),
                                planningModel = planningModel.trim(),
                                fastModel = fastModel.trim(),
                                visionModel = visionModel.trim(),
                                maxTokens = parsedMax
                            )
                        }
                        statusMsg = "Konfigurasi tersimpan."
                    }) {
                        Text("Simpan")
                    }
                }

                if (statusMsg.isNotBlank()) {
                    Text(statusMsg, style = MaterialTheme.typography.bodySmall, color = AkiraGreen)
                }

                OutlinedTextField(
                    value = selectedModel,
                    onValueChange = { selectedModel = it },
                    label = { Text("Model Utama (Default)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = maxTokensInput,
                    onValueChange = { maxTokensInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Max Tokens (0 = tanpa batas / ikut limit model)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (profile.cachedModels.isNotEmpty()) {
                    OutlinedTextField(
                        value = modelFilter,
                        onValueChange = { modelFilter = it },
                        label = { Text("Cari dari ${profile.cachedModels.size} model...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val filtered = remember(profile.cachedModels, modelFilter) {
                        profile.cachedModels.filter { it.contains(modelFilter, ignoreCase = true) }.take(12)
                    }
                    filtered.forEach { m ->
                        Text(
                            text = if (m == selectedModel) "● $m" else "○ $m",
                            color = if (m == selectedModel) AkiraAccent else AkiraTextSecondary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedModel = m
                                    app.providerStore.updateProfile { it.copy(defaultModel = m) }
                                }
                                .padding(vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Model Routing Mode: Fixed (default) vs Auto-Route
        Card(
            colors = CardDefaults.cardColors(containerColor = AkiraSurface),
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mode Pemilihan Model Agent", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = profile.routingMode == RoutingMode.FIXED,
                        onClick = { app.providerStore.updateProfile { it.copy(routingMode = RoutingMode.FIXED) } },
                        label = { Text("Tetap (Fixed)") }
                    )
                    FilterChip(
                        selected = profile.routingMode == RoutingMode.AUTO_ROUTE,
                        onClick = { app.providerStore.updateProfile { it.copy(routingMode = RoutingMode.AUTO_ROUTE) } },
                        label = { Text("Auto-Route per Tugas") }
                    )
                }
                if (profile.routingMode == RoutingMode.AUTO_ROUTE) {
                    Text(
                        "Kosongkan untuk auto-detect dari daftar model yang di-load, atau isi manual per peran:",
                        style = MaterialTheme.typography.bodySmall,
                        color = AkiraTextSecondary
                    )
                    OutlinedTextField(value = codingModel, onValueChange = { codingModel = it }, label = { Text("Model Coding") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = planningModel, onValueChange = { planningModel = it }, label = { Text("Model Planning") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = fastModel, onValueChange = { fastModel = it }, label = { Text("Model Cepat / Riset") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = visionModel, onValueChange = { visionModel = it }, label = { Text("Model Vision / QA Screenshot") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        // Self-installing userspace bootstrap & storage access
        Card(
            colors = CardDefaults.cardColors(containerColor = AkiraSurface),
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Runtime & Akses File Android", fontWeight = FontWeight.SemiBold)
                Text(bootstrapState.statusText, style = MaterialTheme.typography.bodySmall, color = AkiraTextSecondary)
                if (bootstrapState.installing) {
                    LinearProgressIndicator(progress = { bootstrapState.progress }, modifier = Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !bootstrapState.installing,
                        onClick = {
                            scope.launch {
                                val res = app.bootstrapManager.installBootstrap()
                                statusMsg = res.getOrElse { "Gagal: ${it.message}" }
                            }
                        }
                    ) {
                        Text(if (bootstrapState.installed) "Reinstall Bootstrap" else "Install Userspace ARM64")
                    }
                    OutlinedButton(onClick = onRequestAllFilesAccess) {
                        Text("Izin Semua File")
                    }
                }
            }
        }

        // Opt-in Elevated Access (Shizuku rish & Root su)
        var rishPathInput by remember(profile.rishPath) { mutableStateOf(profile.rishPath) }
        var elevatedTestOutput by remember { mutableStateOf("") }
        val elevatedStatus = remember(profile.rishPath, elevatedTestOutput) {
            app.elevatedExecutor.detectStatus(profile.rishPath)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = AkiraSurface),
            border = BorderStroke(1.dp, AkiraBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Akses Elevated (Opsional: Shizuku & Root)", fontWeight = FontWeight.SemiBold)
                Text(
                    "Aktifkan hanya jika ingin agen menjalankan perintah `pm`, `logcat`, `Android/data`, atau `su` lewat tool `run_elevated`.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AkiraTextSecondary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Izinkan Shizuku (rish)", fontWeight = FontWeight.Medium)
                        Text(
                            text = "App Shizuku: ${if (elevatedStatus.shizukuAppInstalled) "Terpasang" else "Tidak ada"} · rish: ${elevatedStatus.rishFoundPath ?: "belum ditemukan"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (elevatedStatus.rishFoundPath != null) AkiraGreen else AkiraTextSecondary
                        )
                    }
                    Switch(
                        checked = profile.allowShizuku,
                        onCheckedChange = { checked ->
                            app.providerStore.updateProfile { it.copy(allowShizuku = checked) }
                        }
                    )
                }

                if (profile.allowShizuku) {
                    OutlinedTextField(
                        value = rishPathInput,
                        onValueChange = {
                            rishPathInput = it
                            app.providerStore.updateProfile { p -> p.copy(rishPath = it.trim()) }
                        },
                        label = { Text("Path rish kustom (kosong = auto files/usr/bin/rish)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Izinkan Root (su)", fontWeight = FontWeight.Medium)
                        Text(
                            text = "Binary su: ${elevatedStatus.suFoundPath ?: "tidak terdeteksi"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (elevatedStatus.suFoundPath != null) AkiraGreen else AkiraTextSecondary
                        )
                    }
                    Switch(
                        checked = profile.allowRoot,
                        onCheckedChange = { checked ->
                            app.providerStore.updateProfile { it.copy(allowRoot = checked) }
                        }
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = profile.allowShizuku,
                        onClick = {
                            elevatedTestOutput = "Menguji Shizuku..."
                            scope.launch {
                                val res = app.elevatedExecutor.runShizuku(profile, "id")
                                elevatedTestOutput = "Shizuku (exit ${res.exitCode}): ${res.combinedOutput(300)}"
                            }
                        }
                    ) { Text("Tes Shizuku") }

                    OutlinedButton(
                        enabled = profile.allowRoot,
                        onClick = {
                            elevatedTestOutput = "Menguji Root..."
                            scope.launch {
                                val res = app.elevatedExecutor.runRoot(profile, "id")
                                elevatedTestOutput = "Root (exit ${res.exitCode}): ${res.combinedOutput(300)}"
                            }
                        }
                    ) { Text("Tes Root") }
                }

                if (elevatedTestOutput.isNotBlank()) {
                    Text(elevatedTestOutput, style = MaterialTheme.typography.bodySmall, color = AkiraAccent)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}
