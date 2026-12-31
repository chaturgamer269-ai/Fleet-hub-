package com.fleethub.tracker.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CacheManagerTest {

    @Test
    fun formatBytes_formatsUnitsCleanly() {
        assertEquals("0 B", CacheManager.formatBytes(0))
        assertEquals("512 B", CacheManager.formatBytes(512))
        assertEquals("10 KB", CacheManager.formatBytes(10 * 1024L))
        assertEquals("2.5 MB", CacheManager.formatBytes((2.5 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", CacheManager.formatBytes((1.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun isSafeCacheDirName_allowsOnlyCacheDirectories() {
        assertTrue(CacheManager.isSafeCacheDirName("Cache"))
        assertTrue(CacheManager.isSafeCacheDirName("Code Cache"))
        assertTrue(CacheManager.isSafeCacheDirName("GPUCache"))
        assertTrue(CacheManager.isSafeCacheDirName("ShaderCache"))
        assertTrue(CacheManager.isSafeCacheDirName("GrShaderCache"))
    }

    @Test
    fun isSafeCacheDirName_protectsCookiesStorageAndVault() {
        assertFalse(CacheManager.isSafeCacheDirName("Cookies"))
        assertFalse(CacheManager.isSafeCacheDirName("Cookies-journal"))
        assertFalse(CacheManager.isSafeCacheDirName("Local Storage"))
        assertFalse(CacheManager.isSafeCacheDirName("Session Storage"))
        assertFalse(CacheManager.isSafeCacheDirName("IndexedDB"))
        assertFalse(CacheManager.isSafeCacheDirName("databases"))
        assertFalse(CacheManager.isSafeCacheDirName("Web Data"))
        assertFalse(CacheManager.isSafeCacheDirName("Preferences"))
        assertFalse(CacheManager.isSafeCacheDirName("transporters.vault"))
        assertFalse(CacheManager.isSafeCacheDirName("settings.json"))
    }

    @Test
    fun clearDirectoryContents_deletesCacheFilesWhilePreservingProtectedFiles() {
        val tempRoot = Files.createTempDirectory("fleethub_cache_test").toFile()
        try {
            val tileFile = tempRoot.resolve("tile_123.png").apply { writeBytes(ByteArray(2048)) }
            val subDir = tempRoot.resolve("Cache_Data").apply { mkdirs() }
            val nestedFile = subDir.resolve("entry.bin").apply { writeBytes(ByteArray(4096)) }
            val protectedCookie = tempRoot.resolve("Cookies").apply { writeText("session=keep") }

            val freed = CacheManager.clearDirectoryContents(tempRoot)

            assertEquals(6144L, freed)
            assertFalse(tileFile.exists())
            assertFalse(nestedFile.exists())
            assertFalse(subDir.exists())
            assertTrue(protectedCookie.exists())
            assertEquals("session=keep", protectedCookie.readText())
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
