package com.akiracode.app

import com.akiracode.app.skills.SkillParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillParserTest {

    @Test
    fun parsesYamlFrontmatterAndMultilineDescription() {
        val md = """
            ---
            name: demo-skill
            description: >
              First line of description
              and second line.
            ---

            # Instructions
            Run tests first.
        """.trimIndent()

        val parsed = SkillParser.parse(md, "fallback")
        assertEquals("demo-skill", parsed.name)
        assertEquals("First line of description and second line.", parsed.description)
        assertTrue(parsed.body.contains("Run tests first."))
    }

    @Test
    fun fallsBackWhenNoFrontmatter() {
        val parsed = SkillParser.parse("# Plain skill\nDo work.", "plain")
        assertEquals("plain", parsed.name)
        assertEquals("# Plain skill", parsed.description)
    }
}
