package com.akiracode.app

import com.akiracode.app.tools.FileTools
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class FileToolsTest {

    @Test
    fun writeReadReplaceAndDiffWork() {
        val dir = createTempDirectory("akiracode_test").toFile()
        try {
            val writeRes = FileTools.writeFile(dir.absolutePath, "hello.txt", "line1\nline2\nline3")
            assertTrue(writeRes.contains("Wrote"))

            val readRes = FileTools.readFile(dir.absolutePath, "hello.txt", 1, 2)
            assertTrue(readRes.contains("1: line1"))
            assertTrue(readRes.contains("2: line2"))

            val repRes = FileTools.replaceInFile(dir.absolutePath, "hello.txt", "line2", "LINE_TWO")
            assertTrue(repRes.contains("-2: line2"))
            assertTrue(repRes.contains("+2: LINE_TWO"))

            val searchRes = FileTools.searchFiles(dir.absolutePath, "LINE_TWO")
            assertTrue(searchRes.contains("hello.txt:2"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
