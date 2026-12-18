package com.example.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdateManifestParserTest {
    private val validManifest = """
        {
          "schemaVersion": 1,
          "packageName": "com.aistudio.studentmanager.xpseeg",
          "versionCode": 202612102,
          "versionName": "1.0.8",
          "apkUrl": "https://github.com/moooatman2007-cpu/madar-download_updat/releases/latest/download/Madar-Teacher.apk",
          "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
          "releaseNotes": "تحسينات وإصلاحات."
        }
    """.trimIndent()

    @Test
    fun parse_validManifest_returnsUpdateMetadata() {
        val parsed = AppUpdateManifestParser.parse(validManifest)

        assertNotNull(parsed)
        assertEquals(202612102, parsed?.versionCode)
        assertEquals("1.0.8", parsed?.versionName)
        assertEquals("a".repeat(64), parsed?.sha256)
    }

    @Test
    fun parse_wrongPackage_isRejected() {
        val tampered = validManifest.replace(
            "com.aistudio.studentmanager.xpseeg",
            "com.example.other"
        )

        assertNull(AppUpdateManifestParser.parse(tampered))
    }

    @Test
    fun parse_nonGithubOrUnexpectedApkUrl_isRejected() {
        val externalUrl = validManifest.replace(
            "https://github.com/moooatman2007-cpu/madar-download_updat/releases/latest/download/Madar-Teacher.apk",
            "https://example.com/Madar-Teacher.apk"
        )
        val differentAsset = validManifest.replace(
            "Madar-Teacher.apk",
            "another-file.apk"
        )

        assertNull(AppUpdateManifestParser.parse(externalUrl))
        assertNull(AppUpdateManifestParser.parse(differentAsset))
    }

    @Test
    fun parse_invalidVersionOrChecksum_isRejected() {
        val invalidVersion = validManifest.replace(
            "\"versionCode\": 202612102",
            "\"versionCode\": -1"
        )
        val invalidChecksum = validManifest.replace("a".repeat(64), "not-a-sha256")

        assertNull(AppUpdateManifestParser.parse(invalidVersion))
        assertNull(AppUpdateManifestParser.parse(invalidChecksum))
    }
}
