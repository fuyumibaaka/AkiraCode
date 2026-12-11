package com.akiracode.app.runtime

import android.content.Context
import android.os.Build
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class BootstrapState(
    val installed: Boolean = false,
    val installing: Boolean = false,
    val progress: Float = 0f,
    val statusText: String = "Belum terpasang (menggunakan /system/bin/sh)",
    val arch: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
)

/**
 * Self-installing userspace bootstrap manager.
 * Downloads a Termux-compatible ARM64/x86_64 bootstrap archive into filesDir/usr
 * and installs a lightweight `pkg` wrapper so the agent can install git, python, nodejs, etc.
 */
class BootstrapManager(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val prefixDir = File(context.filesDir, "usr")
    private val markerFile = File(prefixDir, ".akiracode_bootstrap_ready")

    private val _state = MutableStateFlow(checkCurrentState())
    val state: StateFlow<BootstrapState> = _state.asStateFlow()

    fun checkCurrentState(): BootstrapState {
        val ready = markerFile.exists() && File(prefixDir, "bin").exists()
        val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return BootstrapState(
            installed = ready,
            installing = false,
            progress = if (ready) 1f else 0f,
            statusText = if (ready) "Userspace aktif ($arch) di ${prefixDir.absolutePath}" else "Belum terpasang (pakai /system/bin/sh)",
            arch = arch
        )
    }

    fun refresh() {
        _state.value = checkCurrentState()
    }

    suspend fun installBootstrap(
        customUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        val termuxArch = when {
            abi.contains("arm64") -> "aarch64"
            abi.contains("x86_64") -> "x86_64"
            abi.contains("armeabi") -> "arm"
            else -> "aarch64"
        }

        val url = customUrl?.takeIf { it.isNotBlank() }
            ?: "https://github.com/termux/termux-packages/releases/latest/download/bootstrap-$termuxArch.zip"

        _state.value = _state.value.copy(
            installing = true,
            progress = 0.05f,
            statusText = "Mengunduh bootstrap-$termuxArch.zip..."
        )

        runCatching {
            val zipFile = File(context.cacheDir, "bootstrap-$termuxArch.zip")
            val request = Request.Builder().url(url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Gagal mengunduh bootstrap: HTTP ${response.code}")
                }
                val body = response.body ?: error("Response body kosong")
                val totalBytes = body.contentLength().coerceAtLeast(1L)
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(zipFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val p = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0.05f, 0.65f)
                            _state.value = _state.value.copy(
                                progress = p,
                                statusText = "Mengunduh bootstrap (${downloaded / 1024 / 1024} MB)..."
                            )
                        }
                    }
                }
            }

            _state.value = _state.value.copy(progress = 0.7f, statusText = "Mengekstrak userspace ke files/usr...")
            if (prefixDir.exists()) prefixDir.deleteRecursively()
            prefixDir.mkdirs()

            val symlinks = mutableListOf<Pair<String, String>>()
            ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.name == "SYMLINKS.txt") {
                        val content = zis.bufferedReader().readText()
                        content.lineSequence()
                            .filter { it.isNotBlank() }
                            .forEach { line ->
                                val parts = line.split("←")
                                if (parts.size == 2) {
                                    symlinks.add(parts[0] to parts[1])
                                }
                            }
                    } else {
                        val target = File(prefixDir, entry.name)
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use { out -> zis.copyTo(out) }
                            if (entry.name.startsWith("bin/") ||
                                entry.name.startsWith("libexec/") ||
                                entry.name.startsWith("lib/apt/")
                            ) {
                                target.setExecutable(true, false)
                            }
                        }
                    }
                    zis.closeEntry()
                }
            }

            _state.value = _state.value.copy(progress = 0.9f, statusText = "Menautkan symlinks & helper AkiraCode...")
            symlinks.forEach { (oldPath, newPath) ->
                runCatching {
                    val linkFile = File(prefixDir, newPath)
                    linkFile.parentFile?.mkdirs()
                    if (linkFile.exists()) linkFile.delete()
                    Os.symlink(oldPath, linkFile.absolutePath)
                }
            }

            installHelperWrappers()
            markerFile.writeText("installed=$termuxArch\n")
            zipFile.delete()

            _state.value = checkCurrentState()
            "Bootstrap $termuxArch berhasil dipasang di ${prefixDir.absolutePath}"
        }.onFailure { err ->
            _state.value = _state.value.copy(
                installing = false,
                progress = 0f,
                statusText = "Gagal pasang bootstrap: ${err.message}"
            )
        }
    }

    private fun installHelperWrappers() {
        val binDir = File(prefixDir, "bin").apply { mkdirs() }
        val infoScript = File(binDir, "akira-env")
        infoScript.writeText(
            """#!/system/bin/sh
echo "AkiraCode Userspace"
echo "HOME=${'$'}HOME"
echo "PREFIX=${'$'}PREFIX"
echo "PATH=${'$'}PATH"
"""
        )
        infoScript.setExecutable(true, false)
    }
}
