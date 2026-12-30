package com.fleethub.tracker.web

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SavedReportResult(
    val fileName: String,
    val mimeType: String,
    val uri: Uri?,
    val sizeBytes: Long
)

object ReportDownloadHelper {
    private const val MAX_REPORT_BYTES = 50L * 1024L * 1024L // 50 MB safety cap

    private val extensionToMime = mapOf(
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "xls" to "application/vnd.ms-excel",
        "csv" to "text/csv",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "json" to "application/json",
        "txt" to "text/plain",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg"
    )

    private val mimeToExtension = mapOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
        "application/vnd.ms-excel" to "xls",
        "application/msexcel" to "xls",
        "text/csv" to "csv",
        "application/csv" to "csv",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "application/x-zip-compressed" to "zip",
        "application/json" to "json",
        "text/plain" to "txt",
        "image/png" to "png",
        "image/jpeg" to "jpg"
    )

    /**
     * JavaScript injected on non-login/non-verification pages to:
     * 1) Preserve blob URLs for 5s if revoked immediately after click (common in Fleetx / FileSaver.js).
     * 2) Capture `<a download="...">` filenames and transfer blob/data report bytes to FleetHubDownloader.
     */
    val installBlobDownloadHookScript: String = """
        (function() {
            try {
                if (window.__fleethubBlobHookInstalled) return;
                window.__fleethubBlobHookInstalled = true;

                window.__fleethubLastDownloadName = '';
                var originalRevoke = URL.revokeObjectURL;
                if (typeof originalRevoke === 'function') {
                    URL.revokeObjectURL = function(url) {
                        setTimeout(function() {
                            try { originalRevoke.call(URL, url); } catch (e) {}
                        }, 5000);
                    };
                }

                function sendBlobToNative(href, filename, fallbackMime) {
                    if (!window.FleetHubDownloader || !href) return false;
                    if (href.indexOf('blob:') === 0) {
                        fetch(href)
                            .then(function(r) { return r.blob(); })
                            .then(function(blob) {
                                var reader = new FileReader();
                                reader.onloadend = function() {
                                    if (typeof reader.result === 'string') {
                                        window.FleetHubDownloader.saveDataUrl(
                                            reader.result,
                                            filename || '',
                                            blob.type || fallbackMime || ''
                                        );
                                    }
                                };
                                reader.readAsDataURL(blob);
                            })
                            .catch(function() {});
                        return true;
                    }
                    if (href.indexOf('data:') === 0) {
                        window.FleetHubDownloader.saveDataUrl(
                            href,
                            filename || '',
                            fallbackMime || ''
                        );
                        return true;
                    }
                    return false;
                }

                window.__fleethubFetchAndSaveBlob = sendBlobToNative;

                var originalClick = HTMLAnchorElement.prototype.click;
                HTMLAnchorElement.prototype.click = function() {
                    try {
                        var href = this.getAttribute('href') || this.href || '';
                        var dlName = this.getAttribute('download') || '';
                        if (dlName) {
                            window.__fleethubLastDownloadName = dlName;
                        }
                        if ((href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) &&
                            this.hasAttribute('download')) {
                            if (sendBlobToNative(href, dlName, '')) {
                                return;
                            }
                        }
                    } catch (e) {}
                    return originalClick.apply(this, arguments);
                };

                document.addEventListener('click', function(ev) {
                    try {
                        var el = ev.target;
                        while (el && el.tagName !== 'A') el = el.parentElement;
                        if (!el) return;
                        var href = el.getAttribute('href') || el.href || '';
                        var dlName = el.getAttribute('download') || '';
                        if (dlName) {
                            window.__fleethubLastDownloadName = dlName;
                        }
                        if ((href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) &&
                            el.hasAttribute('download')) {
                            ev.preventDefault();
                            sendBlobToNative(href, dlName, '');
                        }
                    } catch (e) {}
                }, true);
            } catch (e) {}
        })();
    """.trimIndent()

    fun buildFetchBlobScript(blobUrl: String, suggestedName: String, mimeType: String): String {
        val safeUrl = org.json.JSONObject.quote(blobUrl)
        val safeName = org.json.JSONObject.quote(suggestedName)
        val safeMime = org.json.JSONObject.quote(mimeType)
        return """
            (function() {
                try {
                    var name = $safeName || window.__fleethubLastDownloadName || '';
                    if (typeof window.__fleethubFetchAndSaveBlob === 'function') {
                        window.__fleethubFetchAndSaveBlob($safeUrl, name, $safeMime);
                        return;
                    }
                    fetch($safeUrl)
                        .then(function(r) { return r.blob(); })
                        .then(function(blob) {
                            var reader = new FileReader();
                            reader.onloadend = function() {
                                if (typeof reader.result === 'string' && window.FleetHubDownloader) {
                                    window.FleetHubDownloader.saveDataUrl(
                                        reader.result,
                                        name,
                                        blob.type || $safeMime || ''
                                    );
                                }
                            };
                            reader.readAsDataURL(blob);
                        })
                        .catch(function() {});
                } catch (e) {}
            })();
        """.trimIndent()
    }

    data class DecodedDataUrl(
        val bytes: ByteArray,
        val mimeType: String
    )

    fun decodeDataUrl(dataUrl: String, fallbackMimeType: String = ""): DecodedDataUrl? {
        if (!dataUrl.startsWith("data:", ignoreCase = true)) return null
        val commaIndex = dataUrl.indexOf(',')
        if (commaIndex < 5) return null

        val header = dataUrl.substring(5, commaIndex)
        val payload = dataUrl.substring(commaIndex + 1)

        val parts = header.split(";").map { it.trim() }.filter { it.isNotEmpty() }
        val isBase64 = parts.any { it.equals("base64", ignoreCase = true) }
        val headerMime = parts.firstOrNull { !it.equals("base64", ignoreCase = true) && it.contains("/") }
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        val resolvedMime = headerMime.ifBlank {
            fallbackMimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        }.ifBlank { "application/octet-stream" }

        val bytes = try {
            if (isBase64) {
                java.util.Base64.getMimeDecoder().decode(payload)
            } else {
                URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8").toByteArray(Charsets.UTF_8)
            }
        } catch (_: Exception) {
            return null
        }

        if (bytes.isEmpty() || bytes.size.toLong() > MAX_REPORT_BYTES) {
            return null
        }
        return DecodedDataUrl(bytes = bytes, mimeType = resolvedMime)
    }

    fun resolveFileNameAndMime(
        rawFileName: String,
        rawMimeType: String,
        accountLabel: String = ""
    ): Pair<String, String> {
        val cleanMimeInput = rawMimeType.substringBefore(';').trim().lowercase(Locale.ROOT)

        // Strip directory segments and unsafe characters
        val baseRaw = rawFileName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
            .replace(Regex("[\\r\\n\\t:*?\"<>|]+"), "_")
            .replace("..", "_")
            .trim()

        val hasUsableRawName = baseRaw.isNotBlank() &&
            !baseRaw.equals("download", ignoreCase = true) &&
            !baseRaw.equals("downloadfile.bin", ignoreCase = true) &&
            !baseRaw.equals("blob", ignoreCase = true)

        val existingExt = if (hasUsableRawName && baseRaw.contains('.')) {
            baseRaw.substringAfterLast('.').lowercase(Locale.ROOT)
        } else {
            ""
        }

        // Resolve best MIME type (prefer specific extension if server reported octet-stream)
        val mimeFromExt = extensionToMime[existingExt]
            ?: if (existingExt.isNotBlank()) {
                runCatching { MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(existingExt) }.getOrNull()
            } else {
                null
            }

        val resolvedMime = when {
            cleanMimeInput.isNotBlank() && cleanMimeInput != "application/octet-stream" -> cleanMimeInput
            !mimeFromExt.isNullOrBlank() -> mimeFromExt
            cleanMimeInput.isNotBlank() -> cleanMimeInput
            else -> "application/octet-stream"
        }

        val preferredExt = when {
            existingExt.isNotBlank() && existingExt != "bin" -> existingExt
            else -> mimeToExtension[resolvedMime]
                ?: runCatching { MimeTypeMap.getSingleton()?.getExtensionFromMimeType(resolvedMime) }.getOrNull()
                ?: "bin"
        }

        val finalName = if (hasUsableRawName) {
            val stem = if (existingExt.isNotBlank()) baseRaw.substringBeforeLast('.') else baseRaw
            val safeStem = stem.ifBlank { defaultStem(accountLabel) }.take(80)
            "$safeStem.$preferredExt"
        } else {
            "${defaultStem(accountLabel)}.$preferredExt"
        }

        return finalName to resolvedMime
    }

    private fun defaultStem(accountLabel: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = accountLabel
            .trim()
            .replace(Regex("[^a-zA-Z0-9]+"), "_")
            .trim('_')
            .take(24)
            .ifBlank { "FleetHub" }
        return "${prefix}_Report_$stamp"
    }

    fun saveToDownloads(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): SavedReportResult? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: run {
                    resolver.delete(uri, null, null)
                    return null
                }
                val doneValues = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                SavedReportResult(
                    fileName = fileName,
                    mimeType = mimeType,
                    uri = uri,
                    sizeBytes = bytes.size.toLong()
                )
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: File(context.filesDir, "downloads")
                dir.mkdirs()
                val target = uniqueFile(dir, fileName)
                FileOutputStream(target).use { out ->
                    out.write(bytes)
                    out.flush()
                }
                SavedReportResult(
                    fileName = target.name,
                    mimeType = mimeType,
                    uri = Uri.fromFile(target),
                    sizeBytes = bytes.size.toLong()
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun uniqueFile(dir: File, fileName: String): File {
        var candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate
        val stem = fileName.substringBeforeLast('.', fileName)
        val ext = if (fileName.contains('.')) ".${fileName.substringAfterLast('.')}" else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$i$ext")
            i++
        }
        return candidate
    }
}
