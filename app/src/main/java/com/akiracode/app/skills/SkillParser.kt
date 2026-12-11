package com.akiracode.app.skills

data class ParsedSkill(
    val name: String,
    val description: String,
    val body: String
)

object SkillParser {
    fun parse(markdown: String, fallbackName: String): ParsedSkill {
        val trimmed = markdown.trimStart()
        if (!trimmed.startsWith("---")) {
            return ParsedSkill(
                name = fallbackName,
                description = trimmed.lineSequence().firstOrNull { it.isNotBlank() }?.take(180) ?: "",
                body = markdown
            )
        }

        val lines = trimmed.lines()
        val endIdx = lines.drop(1).indexOfFirst { it.trim() == "---" }.let { if (it >= 0) it + 1 else -1 }
        if (endIdx < 0) {
            return ParsedSkill(name = fallbackName, description = "", body = markdown)
        }

        val frontmatter = lines.subList(1, endIdx)
        val body = lines.drop(endIdx + 1).joinToString("\n").trim()

        var name = fallbackName
        var description = ""
        var readingMultilineDesc = false
        val descLines = mutableListOf<String>()

        for (line in frontmatter) {
            if (readingMultilineDesc) {
                if (line.startsWith("  ") || line.startsWith("\t")) {
                    descLines.add(line.trim())
                    continue
                } else {
                    readingMultilineDesc = false
                }
            }
            val clean = line.trim()
            when {
                clean.startsWith("name:") -> {
                    name = clean.removePrefix("name:").trim().trim('"', '\'')
                }
                clean.startsWith("description:") -> {
                    val value = clean.removePrefix("description:").trim()
                    if (value == ">" || value == "|") {
                        readingMultilineDesc = true
                    } else {
                        description = value.trim('"', '\'')
                    }
                }
            }
        }

        if (descLines.isNotEmpty()) {
            description = descLines.joinToString(" ")
        }

        return ParsedSkill(
            name = name.ifBlank { fallbackName },
            description = description,
            body = body
        )
    }
}
