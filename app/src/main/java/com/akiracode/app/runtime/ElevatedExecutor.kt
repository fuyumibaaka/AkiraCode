package com.akiracode.app.runtime

import android.content.Context
import com.akiracode.app.data.ProviderProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class ElevatedStatus(
    val shizukuAppInstalled: Boolean,
    val rishFoundPath: String?,
    val suFoundPath: String?
)

/**
 * Opt-in elevated command runner for Shizuku (`rish`, uid=2000) and Root (`su`, uid=0).
 * Always gated behind explicit user toggles in Settings (`allowShizuku` / `allowRoot`).
 */
class ElevatedExecutor(
    private val context: Context,
    private val shellExecutor: ShellExecutor
) {

    fun detectStatus(customRishPath: String = ""): ElevatedStatus {
        val shizukuInstalled = runCatching {
            context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            true
        }.getOrDefault(false)

        val rishCandidates = listOfNotNull(
            customRishPath.takeIf { it.isNotBlank() },
            File(shellExecutor.binDir, "rish").absolutePath,
            File(context.filesDir, "rish").absolutePath,
            "/data/local/tmp/rish"
        )
        val rishPath = rishCandidates.firstOrNull { File(it).exists() }

        val suCandidates = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su"
        )
        val suPath = suCandidates.firstOrNull { File(it).exists() }

        return ElevatedStatus(
            shizukuAppInstalled = shizukuInstalled,
            rishFoundPath = rishPath,
            suFoundPath = suPath
        )
    }

    suspend fun runShizuku(
        profile: ProviderProfile,
        command: String,
        timeoutMs: Long = 60_000L
    ): ShellResult {
        if (!profile.allowShizuku) {
            return ShellResult(-1, "", "Error: Fitur Shizuku belum diizinkan. Aktifkan 'Izinkan Shizuku (rish)' di Settings.")
        }
        val status = detectStatus(profile.rishPath)
        val rish = status.rishFoundPath
            ?: return ShellResult(
                -1,
                "",
                "Error: Binary/script 'rish' tidak ditemukan. Salin 'rish' & 'rish_shizuku.dex' dari aplikasi Shizuku ke ${File(shellExecutor.binDir, "rish").absolutePath} atau atur path-nya di Settings."
            )

        return execProcess(
            cmd = listOf("/system/bin/sh", rish, "-c", command),
            timeoutMs = timeoutMs,
            extraEnv = mapOf("RISH_APPLICATION_ID" to context.packageName)
        )
    }

    suspend fun runRoot(
        profile: ProviderProfile,
        command: String,
        timeoutMs: Long = 60_000L
    ): ShellResult {
        if (!profile.allowRoot) {
            return ShellResult(-1, "", "Error: Fitur Root belum diizinkan. Aktifkan 'Izinkan Root (su)' di Settings.")
        }
        val suPath = detectStatus(profile.rishPath).suFoundPath ?: "su"
        return execProcess(
            cmd = listOf(suPath, "-c", command),
            timeoutMs = timeoutMs
        )
    }

    private suspend fun execProcess(
        cmd: List<String>,
        timeoutMs: Long,
        extraEnv: Map<String, String> = emptyMap()
    ): ShellResult = withContext(Dispatchers.IO) {
        runCatching {
            val pb = ProcessBuilder(cmd)
                .directory(context.filesDir)
                .redirectErrorStream(false)
            pb.environment().putAll(shellExecutor.buildEnvironment())
            pb.environment().putAll(extraEnv)

            val process = pb.start()
            val stdout = StringBuilder()
            val stderr = StringBuilder()

            val done = withTimeoutOrNull(timeoutMs) {
                val tOut = Thread {
                    process.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { stdout.appendLine(it) }
                    }
                }
                val tErr = Thread {
                    process.errorStream.bufferedReader().useLines { lines ->
                        lines.forEach { stderr.appendLine(it) }
                    }
                }
                tOut.start()
                tErr.start()
                val code = process.waitFor()
                tOut.join(2000)
                tErr.join(2000)
                ShellResult(code, stdout.toString(), stderr.toString(), timedOut = false)
            }

            if (done == null) {
                process.destroyForcibly()
                ShellResult(-1, stdout.toString(), stderr.toString(), timedOut = true)
            } else {
                done
            }
        }.getOrElse { err ->
            ShellResult(-1, "", "Elevated exec error: ${err.message}")
        }
    }
}
