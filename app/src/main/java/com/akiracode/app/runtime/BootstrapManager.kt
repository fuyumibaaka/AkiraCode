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
 * Downloads a Termux-compatible ARM64/x86_64 bootstrap archive into filesDir/usr,
 * patches hardcoded /data/data/com.termux/files/usr shebangs to $PREFIX,
 * configures DNS (.curlrc + resolv.conf), and installs a native prefix-aware `pkg` manager.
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

    private fun detectTermuxArch(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return when {
            abi.contains("arm64") -> "aarch64"
            abi.contains("x86_64") -> "x86_64"
            abi.contains("armeabi") -> "arm"
            else -> "aarch64"
        }
    }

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

    /**
     * Automatically repairs .curlrc DNS/TLS config, shebangs, apt.conf, and native `pkg`
     * on existing bootstrap installations without requiring a full re-download.
     */
    fun repairIfInstalled() {
        if (File(prefixDir, "bin").exists()) {
            runCatching {
                configureDnsAndTls()
                patchShebangs(File(prefixDir, "bin"))
                installHelperWrappers(detectTermuxArch())
                _state.value = checkCurrentState()
            }
        }
    }

    suspend fun installBootstrap(
        customUrl: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val termuxArch = detectTermuxArch()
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

            _state.value = _state.value.copy(progress = 0.85f, statusText = "Menautkan symlinks, DNS & package manager...")
            symlinks.forEach { (oldPath, newPath) ->
                runCatching {
                    val linkFile = File(prefixDir, newPath)
                    linkFile.parentFile?.mkdirs()
                    if (linkFile.exists()) linkFile.delete()
                    Os.symlink(oldPath, linkFile.absolutePath)
                }
            }

            configureDnsAndTls()
            patchShebangs(File(prefixDir, "bin"))
            installHelperWrappers(termuxArch)

            markerFile.writeText("installed=$termuxArch\nversion=2\n")
            zipFile.delete()

            _state.value = checkCurrentState()
            "Bootstrap $termuxArch + native pkg + DNS berhasil dipasang di ${prefixDir.absolutePath}"
        }.onFailure { err ->
            _state.value = _state.value.copy(
                installing = false,
                progress = 0f,
                statusText = "Gagal pasang bootstrap: ${err.message}"
            )
        }
    }

    private fun configureDnsAndTls() {
        val etcDir = File(prefixDir, "etc").apply { mkdirs() }
        val resolv = File(etcDir, "resolv.conf")
        resolv.writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")

        // .curlrc fixes BOTH DNS (via c-ares --dns-servers) and TLS CA cert path for every curl call
        val certPem = File(prefixDir, "etc/tls/cert.pem")
        val curlrc = File(context.filesDir, ".curlrc")
        curlrc.writeText(
            buildString {
                appendLine("dns-servers = 8.8.8.8,1.1.1.1")
                if (certPem.exists()) {
                    appendLine("cacert = ${certPem.absolutePath}")
                }
            }
        )

        // Relocate apt.conf to app sandbox prefix
        val aptDir = File(etcDir, "apt").apply { mkdirs() }
        File(aptDir, "apt.conf").writeText(
            """Dir "${prefixDir.absolutePath}";
Dir::Etc "${aptDir.absolutePath}";
Dir::State "${File(prefixDir, "var/lib/apt").apply { mkdirs() }.absolutePath}";
Dir::Cache "${File(prefixDir, "var/cache/apt").apply { mkdirs() }.absolutePath}";
Dir::Bin::dpkg "${File(prefixDir, "bin/dpkg").absolutePath}";
Acquire::https::CaInfo "${certPem.absolutePath}";
"""
        )
    }

    private fun patchShebangs(binDir: File) {
        val oldPrefix = "/data/data/com.termux/files/usr"
        val newPrefix = prefixDir.absolutePath
        binDir.listFiles()?.forEach { file ->
            if (!file.isFile || file.length() > 512_000) return@forEach
            runCatching {
                val head = ByteArray(128)
                val read = file.inputStream().use { it.read(head) }
                if (read > 2 && head[0] == '#'.code.toByte() && head[1] == '!'.code.toByte()) {
                    val text = file.readText()
                    if (text.contains(oldPrefix)) {
                        file.writeText(text.replace(oldPrefix, newPrefix))
                        file.setExecutable(true, false)
                    }
                }
            }
        }
    }

    private fun installHelperWrappers(arch: String) {
        val binDir = File(prefixDir, "bin").apply { mkdirs() }
        val prefix = prefixDir.absolutePath
        val bashPath = File(binDir, "bash").takeIf { it.exists() }?.absolutePath ?: "/system/bin/sh"

        // 1. akira-fix-paths: rewrite hardcoded Termux shebangs after installing any package
        val fixPaths = File(binDir, "akira-fix-paths")
        fixPaths.writeText(
            """#!$bashPath
set -e
OLD="/data/data/com.termux/files/usr"
NEW="$prefix"
for f in "$prefix/bin/"*; do
  [ -f "${'$'}f" ] || continue
  [ ! -L "${'$'}f" ] || continue
  head -c 2 "${'$'}f" 2>/dev/null | grep -q '^#!' || continue
  if grep -q "${'$'}OLD" "${'$'}f" 2>/dev/null; then
    sed -i "s|${'$'}OLD|${'$'}NEW|g" "${'$'}f"
    chmod +x "${'$'}f"
  fi
done
"""
        )
        fixPaths.setExecutable(true, false)

        // 2. Native prefix-aware `pkg` package manager (installs Termux .deb directly into $PREFIX)
        val pkgScript = File(binDir, "pkg")
        pkgScript.writeText(
            """#!$bashPath
set -e
export PREFIX="$prefix"
export HOME="${context.filesDir.absolutePath}"
export CURL_HOME="${'$'}HOME"
export LD_LIBRARY_PATH="${'$'}PREFIX/lib"
export CURL_CA_BUNDLE="${'$'}PREFIX/etc/tls/cert.pem"
export SSL_CERT_FILE="${'$'}PREFIX/etc/tls/cert.pem"

ARCH="$arch"
REPO="https://packages.termux.dev/apt/termux-main"
CACHE_DIR="${'$'}PREFIX/var/cache/akira-pkg"
INDEX="${'$'}CACHE_DIR/Packages"
INSTALLED_FILE="${'$'}CACHE_DIR/installed.list"
mkdir -p "${'$'}CACHE_DIR/debs"
touch "${'$'}INSTALLED_FILE"

curl_dl() {
  curl -fSL --dns-servers 8.8.8.8,1.1.1.1 --cacert "${'$'}CURL_CA_BUNDLE" "$@"
}

cmd_update() {
  echo "[pkg] Updating package index (${'$'}ARCH)..."
  curl_dl "${'$'}REPO/dists/stable/main/binary-${'$'}ARCH/Packages" -o "${'$'}INDEX"
  echo "[pkg] Index updated: $(grep -c '^Package:' "${'$'}INDEX") packages available."
}

ensure_index() {
  if [ ! -s "${'$'}INDEX" ]; then
    cmd_update
  fi
}

get_field() {
  local pkg="${'$'}1"
  local field="${'$'}2"
  awk -v p="${'$'}pkg" -v f="${'$'}field" '
    BEGIN { RS=""; FS="\n" }
    {
      found=0; val=""
      for (i=1; i<=NF; i++) {
        if (${'$'}i == "Package: " p) found=1
        if (index(${'$'}i, f ": ") == 1) val=substr(${'$'}i, length(f)+3)
      }
      if (found) { print val; exit }
    }
  ' "${'$'}INDEX"
}

install_one() {
  local pkg="${'$'}1"
  if grep -qx "${'$'}pkg" "${'$'}INSTALLED_FILE" 2>/dev/null; then
    return 0
  fi

  local filename
  filename="$(get_field "${'$'}pkg" "Filename")"
  if [ -z "${'$'}filename" ]; then
    echo "[pkg] Package not found: ${'$'}pkg" >&2
    return 1
  fi

  # Mark early to break circular dependencies
  echo "${'$'}pkg" >> "${'$'}INSTALLED_FILE"

  local deps
  deps="$(get_field "${'$'}pkg" "Depends")"
  if [ -n "${'$'}deps" ]; then
    local IFS=','
    for raw_dep in ${'$'}deps; do
      local dep
      dep="$(echo "${'$'}raw_dep" | sed 's/|.*//; s/(.*)//; s/ //g')"
      [ -z "${'$'}dep" ] && continue
      install_one "${'$'}dep" || true
    done
  fi

  local deb_path="${'$'}CACHE_DIR/debs/${'$'}pkg.deb"
  echo "[pkg] Downloading ${'$'}pkg..."
  curl_dl "${'$'}REPO/${'$'}filename" -o "${'$'}deb_path"

  local tmp_extract="${'$'}CACHE_DIR/tmp_${'$'}pkg"
  rm -rf "${'$'}tmp_extract"
  mkdir -p "${'$'}tmp_extract"

  if command -v dpkg-deb >/dev/null 2>&1; then
    dpkg-deb --fsys-tarfile "${'$'}deb_path" | tar -x -C "${'$'}tmp_extract"
  else
    (cd "${'$'}tmp_extract" && ar x "${'$'}deb_path" && tar -xf data.tar.* -C "${'$'}tmp_extract")
  fi

  if [ -d "${'$'}tmp_extract/data/data/com.termux/files/usr" ]; then
    cp -af "${'$'}tmp_extract/data/data/com.termux/files/usr/." "${'$'}PREFIX/"
  fi

  rm -rf "${'$'}tmp_extract" "${'$'}deb_path"
  echo "[pkg] Installed ${'$'}pkg."
}

case "${'$'}1" in
  update)
    cmd_update
    ;;
  install|in|i)
    shift
    ensure_index
    for arg in "$@"; do
      case "${'$'}arg" in
        -y|--yes) continue ;;
        *) install_one "${'$'}arg" ;;
      esac
    done
    "${'$'}PREFIX/bin/akira-fix-paths" || true
    echo "[pkg] Done."
    ;;
  search)
    ensure_index
    grep -i "^Package:.*${'$'}2" "${'$'}INDEX" | sed 's/^Package: //' | head -n 40
    ;;
  info)
    ensure_index
    awk -v p="${'$'}2" 'BEGIN{RS=""} $0 ~ "(^|\n)Package: " p "(\n|$)" {print; exit}' "${'$'}INDEX"
    ;;
  installed|list-installed)
    sort -u "${'$'}INSTALLED_FILE"
    ;;
  *)
    echo "AkiraCode pkg (Termux repo -> ${'$'}PREFIX)"
    echo "Usage: pkg update | pkg install <pkg...> | pkg search <name> | pkg info <name> | pkg installed"
    ;;
esac
"""
        )
        pkgScript.setExecutable(true, false)

        // 3. akira-env diagnostic helper
        val infoScript = File(binDir, "akira-env")
        infoScript.writeText(
            """#!$bashPath
echo "AkiraCode Userspace ($arch)"
echo "HOME=${'$'}HOME"
echo "PREFIX=${'$'}PREFIX"
echo "CURL_CA_BUNDLE=${'$'}CURL_CA_BUNDLE"
echo "PATH=${'$'}PATH"
"""
        )
        infoScript.setExecutable(true, false)
    }
}
