package com.akiracode.app.runtime

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val timedOut: Boolean = false
) {
    fun combinedOutput(maxChars: Int = 12000): String {
        val raw = buildString {
            if (stdout.isNotBlank()) append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(stderr)
            }
            if (timedOut) append("\n[Command timed out]")
        }.trim()
        return if (raw.length > maxChars) {
            raw.take(maxChars) + "\n... [truncated ${raw.length - maxChars} chars]"
        } else {
            raw
        }
    }
}

class ShellExecutor(private val context: Context) {

    val homeDir: File
        get() = context.filesDir

    val prefixDir: File
        get() = File(context.filesDir, "usr")

    val binDir: File
        get() = File(prefixDir, "bin")

    fun buildEnvironment(): Map<String, String> {
        val path = buildList {
            if (binDir.exists()) add(binDir.absolutePath)
            add("/system/bin")
            add("/system/xbin")
        }.joinToString(":")

        val tmpDir = File(context.cacheDir, "tmp").apply { mkdirs() }
        val libDir = File(prefixDir, "lib")
        val certPem = File(prefixDir, "etc/tls/cert.pem")
        val opensslCnf = File(prefixDir, "etc/tls/openssl.cnf")
        val aptConf = File(prefixDir, "etc/apt/apt.conf")
        val termuxExec = File(libDir, "libtermux-exec.so")

        return buildMap {
            put("HOME", homeDir.absolutePath)
            put("CURL_HOME", homeDir.absolutePath)
            put("PREFIX", prefixDir.absolutePath)
            put("TMPDIR", tmpDir.absolutePath)
            put("PATH", path)
            put("TERM", "xterm-256color")
            put("LANG", "en_US.UTF-8")
            put("GIT_CONFIG_NOSYSTEM", "1")
            if (libDir.exists()) {
                put("LD_LIBRARY_PATH", libDir.absolutePath)
            }
            if (termuxExec.exists()) {
                put("LD_PRELOAD", termuxExec.absolutePath)
            }
            if (certPem.exists()) {
                put("CURL_CA_BUNDLE", certPem.absolutePath)
                put("SSL_CERT_FILE", certPem.absolutePath)
                put("GIT_SSL_CAINFO", certPem.absolutePath)
            }
            if (opensslCnf.exists()) {
                put("OPENSSL_CONF", opensslCnf.absolutePath)
            }
            if (aptConf.exists()) {
                put("APT_CONFIG", aptConf.absolutePath)
            }
        }
    }

    suspend fun run(
        command: String,
        cwd: String = homeDir.absolutePath,
        timeoutMs: Long = 120_000L,
        onLine: ((String) -> Unit)? = null
    ): ShellResult = withContext(Dispatchers.IO) {
        val shellBin = File(binDir, "bash").takeIf { it.exists() && it.canExecute() }?.absolutePath
            ?: File(binDir, "sh").takeIf { it.exists() && it.canExecute() }?.absolutePath
            ?: "/system/bin/sh"

        val workDir = File(cwd).takeIf { it.exists() && it.isDirectory } ?: homeDir
        val pb = ProcessBuilder(shellBin, "-c", command)
            .directory(workDir)
            .redirectErrorStream(false)

        pb.environment().putAll(buildEnvironment())

        val process = pb.start()
        val stdoutBuilder = StringBuilder()
        val stderrBuilder = StringBuilder()

        val result = withTimeoutOrNull(timeoutMs) {
            val outThread = Thread {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        stdoutBuilder.appendLine(line)
                        onLine?.invoke(line)
                    }
                }
            }
            val errThread = Thread {
                process.errorStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        stderrBuilder.appendLine(line)
                        onLine?.invoke(line)
                    }
                }
            }
            outThread.start()
            errThread.start()
            val code = process.waitFor()
            outThread.join(2000)
            errThread.join(2000)
            ShellResult(code, stdoutBuilder.toString(), stderrBuilder.toString(), timedOut = false)
        }

        if (result == null) {
            process.destroyForcibly()
            ShellResult(-1, stdoutBuilder.toString(), stderrBuilder.toString(), timedOut = true)
        } else {
            result
        }
    }
}
