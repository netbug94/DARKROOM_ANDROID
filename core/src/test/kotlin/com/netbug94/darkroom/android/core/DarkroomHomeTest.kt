package com.netbug94.darkroom.android.core

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DarkroomHomeTest {
    @Test
    fun `sizes and clears a folder`() {
        val dir = createTempDirectory("darkroom-home").toFile()
        File(dir, "a/b").mkdirs()
        File(dir, "a/one.png").writeBytes(ByteArray(1000))
        File(dir, "a/b/two.png").writeBytes(ByteArray(24))
        assertEquals(1024, DarkroomHome.sizeOf(dir))
        assertEquals(0, DarkroomHome.sizeOf(File(dir, "missing")))
        dir.deleteRecursively()
        assertFalse(dir.exists())
    }

    @Test
    fun `formats sizes`() {
        assertEquals("0 bytes", DarkroomHome.formatSize(0))
        assertEquals("2 KB", DarkroomHome.formatSize(2048))
        assertEquals("120 MB", DarkroomHome.formatSize(120L shl 20))
        assertEquals("3.9 GB", DarkroomHome.formatSize((3.9 * (1L shl 30)).toLong()))
    }
}
