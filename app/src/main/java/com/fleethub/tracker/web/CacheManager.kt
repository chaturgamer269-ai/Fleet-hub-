package com.fleethub.tracker.web

import android.content.Context
import java.io.File
import java.util.Locale

/**
 * Safely measures and clears temporary HTTP/map/GPU cache directories while
 * strictly preserving cookies, localStorage, sessionStorage, IndexedDB,
 * preferences, and encrypted transporter credentials.
 */
object CacheManager {

    private val allowedWebViewCacheDirNames = setOf(
        "cache",
        "code cache",
        "gpucache",
        "grshadercache",
        "shadercache",
        "dawnwebgpucache",
        "dawngraphitecache"
    )

    private val protectedNames = setOf(
        "cookies",
        "cookies-journal",
        "local storage",
        "session storage",
        "indexeddb",
        "databases",
        "web data",
        "web data-journal",
        "preferences",
        "network persistent state",
        "transporters.vault",
        "cookies_fallback.vault",
        "settings.json"
    )

    fun isSafeCacheDirName(name: String): Boolean {
        val lower = name.trim().lowercase(Locale.ROOT)
        if (lower in protectedNames) return false
        return lower in allowedWebViewCacheDirNames
    }

    fun calculateSafeCacheBytes(context: Context): Long {
        var total = 0L
        total += folderSize(context.cacheDir)
        total += folderSize(context.codeCacheDir)
        context.externalCacheDir?.let { total += folderSize(it) }
        collectWebViewCacheDirs(context).forEach { dir ->
            total += folderSize(dir)
        }
        return total
    }

    /**
     * Deletes only temporary cache contents (app cache dirs + strictly allowlisted
     * WebView cache subdirectories). Returns approximate bytes freed.
     */
    fun clearSafeCacheDirs(context: Context): Long {
        val before = calculateSafeCacheBytes(context)
        context.cacheDir?.let { clearChildren(it) }
        context.codeCacheDir?.let { clearChildren(it) }
        context.externalCacheDir?.let { clearChildren(it) }
        collectWebViewCacheDirs(context).forEach { dir ->
            clearChildren(dir)
        }
        val after = calculateSafeCacheBytes(context)
        return (before - after).coerceAtLeast(0L)
    }

    /** Clears temporary cache only when it exceeds [maxBytes], preserving small asset caches to save mobile data and battery. */
    fun trimCacheIfOverLimit(context: Context, maxBytes: Long): Long {
        val current = calculateSafeCacheBytes(context)
        return if (current > maxBytes) {
            clearSafeCacheDirs(context)
        } else {
            0L
        }
    }

    fun clearDirectoryContents(dir: File): Long {
        val before = folderSize(dir)
        clearChildren(dir)
        val after = folderSize(dir)
        return (before - after).coerceAtLeast(0L)
    }

    private fun collectWebViewCacheDirs(context: Context): List<File> {
        val dataDir = context.dataDir ?: return emptyList()
        val result = mutableListOf<File>()
        val children = dataDir.listFiles().orEmpty()
        for (child in children) {
            if (child.isDirectory && child.name.startsWith("app_webview", ignoreCase = true)) {
                collectSafeCacheSubdirs(child, maxDepth = 4, output = result)
            }
        }
        return result
    }

    private fun collectSafeCacheSubdirs(dir: File, maxDepth: Int, output: MutableList<File>) {
        if (maxDepth < 0) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            val lower = child.name.lowercase(Locale.ROOT)
            if (lower in protectedNames) continue
            if (isSafeCacheDirName(child.name)) {
                output.add(child)
            } else {
                collectSafeCacheSubdirs(child, maxDepth - 1, output)
            }
        }
    }

    private fun folderSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var sum = 0L
        val children = dir.listFiles() ?: return 0L
        for (child in children) {
            sum += folderSize(child)
        }
        return sum
    }

    private fun clearChildren(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            val lower = child.name.lowercase(Locale.ROOT)
            if (lower in protectedNames) continue
            runCatching {
                if (child.isDirectory) {
                    clearChildren(child)
                    child.delete()
                } else {
                    child.delete()
                }
            }
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }
}
