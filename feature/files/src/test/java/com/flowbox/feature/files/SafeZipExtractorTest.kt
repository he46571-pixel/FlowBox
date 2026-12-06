package com.flowbox.feature.files

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SafeZipExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val extractor = SafeZipExtractor()

    private fun createRawZip(entries: List<Pair<String, ByteArray?>>): File {
        val zipFile = tempFolder.newFile("test_${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                if (content != null) {
                    zos.write(content)
                }
                zos.closeEntry()
            }
        }
        return zipFile
    }

    @Test
    fun `listEntries and extractAllSafely succeed on valid nested archive`() = runTest {
        val zipFile = createRawZip(
            listOf(
                "photos/" to null,
                "photos/tokyo.txt" to "tokyo-night".toByteArray(),
                "readme.md" to "hello flowbox".toByteArray(),
            ),
        )
        val targetDir = tempFolder.newFolder("extract_ok")

        val listed = extractor.listEntries(zipFile.absolutePath).getOrThrow()
        assertEquals(3, listed.size)
        assertTrue(listed.any { it.entryPath == "photos/tokyo.txt" && !it.isDirectory })

        var lastProgress = 0f
        val result = extractor.extractAllSafely(
            zipPath = zipFile.absolutePath,
            targetDirPath = targetDir.absolutePath,
            onProgress = { lastProgress = it },
        ).getOrThrow()

        assertEquals(2, result.extractedCount)
        assertEquals(1f, lastProgress, 0.001f)
        assertEquals("tokyo-night", File(targetDir, "photos/tokyo.txt").readText())
        assertEquals("hello flowbox", File(targetDir, "readme.md").readText())
    }

    @Test
    fun `extractAllSafely rejects parent traversal Zip Slip entry and writes nothing`() = runTest {
        val sandboxRoot = tempFolder.newFolder("sandbox")
        val targetDir = File(sandboxRoot, "unzip_here").apply { mkdirs() }
        val escapedFile = File(sandboxRoot, "evil.txt")
        assertFalse(escapedFile.exists())

        val maliciousZip = createRawZip(
            listOf(
                "safe.txt" to "safe".toByteArray(),
                "../evil.txt" to "pwned".toByteArray(),
            ),
        )

        val result = extractor.extractAllSafely(
            zipPath = maliciousZip.absolutePath,
            targetDirPath = targetDir.absolutePath,
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is ZipSlipSecurityException)
        assertFalse("Escaped file must never be created", escapedFile.exists())
        assertFalse("Fail-fast validation must not write partial entries", File(targetDir, "safe.txt").exists())
    }

    @Test
    fun `extractAllSafely rejects deep nested traversal and absolute path entries`() = runTest {
        val sandboxRoot = tempFolder.newFolder("sandbox_deep")
        val targetDir = File(sandboxRoot, "target").apply { mkdirs() }

        val deepZip = createRawZip(
            listOf("a/b/../../../escape.txt" to "bad".toByteArray()),
        )
        val deepResult = extractor.extractAllSafely(deepZip.absolutePath, targetDir.absolutePath)
        assertTrue(deepResult.isFailure)
        assertTrue(deepResult.exceptionOrNull() is ZipSlipSecurityException)
        assertFalse(File(sandboxRoot, "escape.txt").exists())

        val absZip = createRawZip(
            listOf("/etc/passwd" to "root".toByteArray()),
        )
        val absResult = extractor.extractAllSafely(absZip.absolutePath, targetDir.absolutePath)
        assertTrue(absResult.isFailure)
        assertTrue(absResult.exceptionOrNull() is ZipSlipSecurityException)
    }

    @Test
    fun `validateEntryDestination blocks backslash traversal drive prefixes and null bytes`() {
        val targetDir = tempFolder.newFolder("canonical_root")

        val badEntries = listOf(
            "..\\evil.txt",
            "C:\\Windows\\system32\\cmd.exe",
            "sub/../../escape.txt",
            "/leading/slash.txt",
            "bad\u0000name.txt",
            "   ",
        )
        for (bad in badEntries) {
            val thrown = runCatching {
                extractor.validateEntryDestination(targetDir, bad)
            }.exceptionOrNull()
            assertTrue("Expected ZipSlipSecurityException for $bad", thrown is ZipSlipSecurityException)
        }

        val ok = extractor.validateEntryDestination(targetDir, "folder/sub/file.mp4")
        assertTrue(ok.canonicalPath.startsWith(targetDir.canonicalPath + File.separator))
    }
}
