package com.akiracode.app.skills

data class SkillInfo(
    val id: String,
    val name: String,
    val description: String,
    val filePath: String,
    val scope: SkillScope,
    val enabled: Boolean = true
)

enum class SkillScope {
    GLOBAL,
    WORKSPACE
}
