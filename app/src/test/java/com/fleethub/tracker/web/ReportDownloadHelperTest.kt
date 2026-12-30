package com.fleethub.tracker.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ReportDownloadHelperTest {

    @Test
    fun decodeDataUrl_decodesBase64XlsxPayload() {
        val original = "PK\u0003\u0004excel-sample-bytes".toByteArray(Charsets.UTF_8)
        val encoded = Base64.getEncoder().encodeToString(original)
        val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        val decoded = ReportDownloadHelper.decodeDataUrl("data:$mime;base64,$encoded")

        assertNotNull(decoded)
        assertEquals(mime, decoded!!.mimeType)
        assertTrue(original.contentEquals(decoded.bytes))
    }

    @Test
    fun decodeDataUrl_decodesPlainCsvPreservingPlusSigns() {
        val csv = "Truck,Delta\nMH31GD2045,+120%20km"
        val decoded = ReportDownloadHelper.decodeDataUrl("data:text/csv;charset=utf-8,$csv")

        assertNotNull(decoded)
        assertEquals("text/csv", decoded!!.mimeType)
        assertEquals("Truck,Delta\nMH31GD2045,+120 km", String(decoded.bytes, Charsets.UTF_8))
    }

    @Test
    fun decodeDataUrl_rejectsInvalidAndNonDataUrls() {
        assertNull(ReportDownloadHelper.decodeDataUrl("https://app.fleetx.io/report"))
        assertNull(ReportDownloadHelper.decodeDataUrl("data:text/csv;base64,"))
    }

    @Test
    fun resolveFileNameAndMime_keepsValidNameAndFixesOctetStreamMime() {
        val (name, mime) = ReportDownloadHelper.resolveFileNameAndMime(
            rawFileName = "History_Report_MH31GD2045.xlsx",
            rawMimeType = "application/octet-stream",
            accountLabel = "Transking"
        )
        assertEquals("History_Report_MH31GD2045.xlsx", name)
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", mime)
    }

    @Test
    fun resolveFileNameAndMime_generatesSafeNameAndExtensionFromMime() {
        val (name, mime) = ReportDownloadHelper.resolveFileNameAndMime(
            rawFileName = "downloadfile.bin",
            rawMimeType = "text/csv; charset=utf-8",
            accountLabel = "Transking"
        )
        assertTrue(name.startsWith("Transking_Report_"))
        assertTrue(name.endsWith(".csv"))
        assertEquals("text/csv", mime)
    }

    @Test
    fun resolveFileNameAndMime_sanitizesPathTraversalCharacters() {
        val (name, mime) = ReportDownloadHelper.resolveFileNameAndMime(
            rawFileName = "../../evil:name?.pdf",
            rawMimeType = "application/pdf",
            accountLabel = "SCC"
        )
        assertEquals("evil_name_.pdf", name)
        assertEquals("application/pdf", mime)
    }
}
