/**
 * Unit test penjaga abstraksi merek: strings.xml bebas app_name dan bebas nama model/penyedia AI.
 */
package com.cashflow.app

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrandAbstractionTest {
    @Test
    fun stringsXml_containsNoAppNameAndNoProviderIdentifiers() {
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        )
        val stringsFile = candidates.firstOrNull { it.isFile }
        assertTrue("strings.xml harus ditemukan", stringsFile != null)
        val content = stringsFile!!.readText(Charsets.UTF_8)
        assertFalse(
            "strings.xml tidak boleh mendefinisikan app_name statis",
            content.contains("""name="app_name"""")
        )
        val lower = content.lowercase()
        val forbidden = listOf("gemini", "deepseek", "openai", "anthropic", "google-genai", "gpt-")
        forbidden.forEach { token ->
            assertFalse("Ditemukan nama penyedia/model terlarang di strings.xml: $token", lower.contains(token))
        }
    }
}
