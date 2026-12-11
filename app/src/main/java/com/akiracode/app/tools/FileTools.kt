package com.akiracode.app.tools

import java.io.File

object FileTools {

    fun resolvePath(workspace: String, path: String): File {
        val f = File(path)
        return if (f.isAbsolute) f else File(workspace, path)
    }

    fun readFile(workspace: String, path: String, startLine: Int? = null, endLine: Int? = null): String {
        val file = resolvePath(workspace, path)
        if (!file.exists()) return "Error: File not found: ${file.absolutePath}"
        if (file.isDirectory) return "Error: Path is a directory: ${file.absolutePath}"
        val lines = file.readLines()
        val from = ((startLine ?: 1) - 1).coerceAtLeast(0)
        val to = (endLine ?: minOf(lines.size, from + 300)).coerceAtMost(lines.size)
        if (from >= lines.size) return "(empty range; total lines = ${lines.size})"
        return buildString {
            appendLine("File: ${file.absolutePath} (lines ${from + 1}..$to of ${lines.size})")
            for (i in from until to) {
                appendLine("${i + 1}: ${lines[i]}")
            }
        }
    }

    fun writeFile(workspace: String, path: String, content: String): String {
        val file = resolvePath(workspace, path)
        val oldContent = if (file.exists() && file.isFile) file.readText() else null
        file.parentFile?.mkdirs()
        file.writeText(content)
        val diff = if (oldContent != null) unifiedDiff(file.name, oldContent, content) else "(new file, ${content.lines().size} lines)"
        return "Wrote ${file.absolutePath} (${content.length} bytes)\n$diff"
    }

    fun replaceInFile(workspace: String, path: String, target: String, replacement: String): String {
        val file = resolvePath(workspace, path)
        if (!file.exists()) return "Error: File not found: ${file.absolutePath}"
        val oldText = file.readText()
        if (!oldText.contains(target)) {
            return "Error: Target text not found in ${file.absolutePath}"
        }
        val newText = oldText.replaceFirst(target, replacement)
        file.writeText(newText)
        return "Updated ${file.absolutePath}\n${unifiedDiff(file.name, oldText, newText)}"
    }

    fun listDir(workspace: String, path: String = "."): String {
        val dir = resolvePath(workspace, path)
        if (!dir.exists()) return "Error: Directory not found: ${dir.absolutePath}"
        if (!dir.isDirectory) return "Error: Not a directory: ${dir.absolutePath}"
        val items = dir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            ?: emptyList()
        if (items.isEmpty()) return "${dir.absolutePath} (empty)"
        return buildString {
            appendLine("Directory: ${dir.absolutePath}")
            items.take(200).forEach { f ->
                val tag = if (f.isDirectory) "[DIR] " else "[FILE]"
                val size = if (f.isFile) " (${f.length()} B)" else ""
                appendLine("$tag ${f.name}$size")
            }
        }
    }

    fun searchFiles(workspace: String, query: String, path: String = "."): String {
        val root = resolvePath(workspace, path)
        if (!root.exists()) return "Error: Path not found: ${root.absolutePath}"
        val matches = mutableListOf<String>()
        root.walkTopDown()
            .onEnter { dir -> dir.name !in setOf(".git", "node_modules", "build", ".gradle") }
            .filter { it.isFile && it.length() < 512_000 }
            .forEach { file ->
                if (matches.size >= 80) return@forEach
                runCatching {
                    file.readLines().forEachIndexed { idx, line ->
                        if (matches.size < 80 && line.contains(query, ignoreCase = true)) {
                            val rel = file.relativeToOrSelf(root).path
                            matches.add("$rel:${idx + 1}: ${line.trim().take(160)}")
                        }
                    }
                }
            }
        return if (matches.isEmpty()) "No matches for '$query' in ${root.absolutePath}" else matches.joinToString("\n")
    }

    fun unifiedDiff(fileName: String, before: String, after: String): String {
        val oldLines = before.lines()
        val newLines = after.lines()
        val sb = StringBuilder()
        sb.appendLine("--- a/$fileName")
        sb.appendLine("+++ b/$fileName")
        val max = maxOf(oldLines.size, newLines.size)
        var changes = 0
        for (i in 0 until max) {
            val o = oldLines.getOrNull(i)
            val n = newLines.getOrNull(i)
            if (o != n) {
                if (o != null) sb.appendLine("-${i + 1}: $o")
                if (n != null) sb.appendLine("+${i + 1}: $n")
                changes++
                if (changes > 60) {
                    sb.appendLine("... [diff truncated]")
                    break
                }
            }
        }
        return sb.toString().trimEnd()
    }
}
