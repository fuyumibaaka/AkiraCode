package com.akiracode.app.skills

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

class SkillManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("akiracode_skills_prefs", Context.MODE_PRIVATE)
    private val client = OkHttpClient()

    val globalSkillsDir: File
        get() = File(context.filesDir, "skills").apply { mkdirs() }

    private val _skills = MutableStateFlow<List<SkillInfo>>(emptyList())
    val skills: StateFlow<List<SkillInfo>> = _skills.asStateFlow()

    init {
        ensureStarterSkill()
        reload()
    }

    private fun ensureStarterSkill() {
        val starterDir = File(globalSkillsDir, "akira-clean-code")
        val starterFile = File(starterDir, "SKILL.md")
        if (!starterFile.exists()) {
            starterDir.mkdirs()
            starterFile.writeText(
                """---
name: akira-clean-code
description: Panduan standar AkiraCode untuk perubahan kode minimal, aman, dan terverifikasi.
---

# Clean Code Guidelines

1. Selalu baca file terkait sebelum mengedit.
2. Gunakan `replace_in_file` untuk perubahan terarah; jangan timpa seluruh file bila hanya sedikit baris yang berubah.
3. Jalankan tes atau verifikasi setelah mengedit kode.
4. Buat artifact ringkasan jika perubahan mencakup beberapa file.
"""
            )
        }
    }

    fun reload(workspacePath: String? = null) {
        val disabled = prefs.getStringSet(KEY_DISABLED, emptySet()) ?: emptySet()
        val found = mutableListOf<SkillInfo>()

        scanDirectory(globalSkillsDir, SkillScope.GLOBAL, disabled, found)
        if (!workspacePath.isNullOrBlank()) {
            val wsSkills = File(workspacePath, ".akiracode/skills")
            if (wsSkills.exists()) {
                scanDirectory(wsSkills, SkillScope.WORKSPACE, disabled, found)
            }
        }

        _skills.value = found.sortedBy { it.name.lowercase() }
    }

    private fun scanDirectory(
        dir: File,
        scope: SkillScope,
        disabled: Set<String>,
        out: MutableList<SkillInfo>
    ) {
        dir.listFiles()?.filter { it.isDirectory }?.forEach { folder ->
            val skillFile = File(folder, "SKILL.md")
            if (skillFile.exists()) {
                val parsed = SkillParser.parse(skillFile.readText(), folder.name)
                val id = "${scope.name.lowercase()}:${folder.name}"
                out.add(
                    SkillInfo(
                        id = id,
                        name = parsed.name,
                        description = parsed.description,
                        filePath = skillFile.absolutePath,
                        scope = scope,
                        enabled = id !in disabled
                    )
                )
            }
        }
    }

    fun toggleSkill(skillId: String, enabled: Boolean) {
        val current = (prefs.getStringSet(KEY_DISABLED, emptySet()) ?: emptySet()).toMutableSet()
        if (enabled) current.remove(skillId) else current.add(skillId)
        prefs.edit().putStringSet(KEY_DISABLED, current).apply()
        _skills.value = _skills.value.map {
            if (it.id == skillId) it.copy(enabled = enabled) else it
        }
    }

    fun createSkill(name: String, description: String, body: String): Result<SkillInfo> = runCatching {
        val slug = name.lowercase().replace(Regex("[^a-z0-9_-]+"), "-").trim('-').ifBlank { "custom-skill" }
        val folder = File(globalSkillsDir, slug).apply { mkdirs() }
        val file = File(folder, "SKILL.md")
        file.writeText(
            """---
name: $slug
description: $description
---

$body
"""
        )
        reload()
        _skills.value.first { it.filePath == file.absolutePath }
    }

    suspend fun importFromUrl(url: String, customName: String? = null): Result<SkillInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = normalizeGithubUrl(url.trim())
            val req = Request.Builder().url(normalizedUrl).build()
            val markdown = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code} saat mengunduh skill")
                resp.body?.string() ?: error("Konten skill kosong")
            }

            val parsed = SkillParser.parse(markdown, customName?.ifBlank { null } ?: "imported-skill")
            val slug = (customName?.ifBlank { null } ?: parsed.name)
                .lowercase()
                .replace(Regex("[^a-z0-9_-]+"), "-")
                .trim('-')
                .ifBlank { "imported-skill" }

            val folder = File(globalSkillsDir, slug).apply { mkdirs() }
            val file = File(folder, "SKILL.md")
            file.writeText(markdown)
            reload()
            _skills.value.first { it.filePath == file.absolutePath }
        }
    }

    fun deleteSkill(skill: SkillInfo) {
        val file = File(skill.filePath)
        file.parentFile?.deleteRecursively()
        reload()
    }

    fun readSkillContent(nameOrPath: String): String {
        val exact = _skills.value.firstOrNull {
            it.name.equals(nameOrPath, ignoreCase = true) ||
                it.id.equals(nameOrPath, ignoreCase = true) ||
                it.filePath == nameOrPath
        }
        val file = if (exact != null) File(exact.filePath) else File(nameOrPath)
        if (!file.exists()) return "Skill tidak ditemukan: $nameOrPath"
        return file.readText()
    }

    fun buildPromptCatalog(): String {
        val active = _skills.value.filter { it.enabled }
        if (active.isEmpty()) return ""
        return buildString {
            appendLine("## Active Skills (use `read_skill` before applying a relevant skill)")
            active.forEach { s ->
                appendLine("- `${s.name}` (${s.filePath}): ${s.description}")
            }
        }
    }

    private fun normalizeGithubUrl(url: String): String {
        // Convert github.com/owner/repo/blob/branch/path -> raw.githubusercontent.com/owner/repo/branch/path
        val blobRegex = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/(.+)$")
        blobRegex.matchEntire(url)?.let { m ->
            return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/${m.groupValues[3]}"
        }
        // Convert github.com/owner/repo -> raw.githubusercontent.com/owner/repo/main/SKILL.md
        val repoRegex = Regex("^https://github\\.com/([^/]+)/([^/]+)/?$")
        repoRegex.matchEntire(url)?.let { m ->
            return "https://raw.githubusercontent.com/${m.groupValues[1]}/${m.groupValues[2]}/main/SKILL.md"
        }
        return url
    }

    companion object {
        private const val KEY_DISABLED = "disabled_skill_ids"
    }
}
