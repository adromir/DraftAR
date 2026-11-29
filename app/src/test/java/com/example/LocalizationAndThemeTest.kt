package com.example

import com.example.util.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LocalizationAndThemeTest {

    @Test
    fun themeMode_hasExpectedEntries() {
        assertEquals(listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK), ThemeMode.entries)
    }

    @Test
    fun stringResources_haveCompleteKeyParityAcrossEnglishGermanAndIndonesian() {
        val resRoot = resolveResDirectory()
        val enFile = File(resRoot, "values/strings.xml")
        val deFile = File(resRoot, "values-de/strings.xml")
        val inFile = File(resRoot, "values-in/strings.xml")

        assertTrue("Missing English strings.xml at ${enFile.absolutePath}", enFile.exists())
        assertTrue("Missing German values-de/strings.xml at ${deFile.absolutePath}", deFile.exists())
        assertTrue("Missing Indonesian values-in/strings.xml at ${inFile.absolutePath}", inFile.exists())

        val enStrings = parseStringResources(enFile)
        val deStrings = parseStringResources(deFile)
        val inStrings = parseStringResources(inFile)

        assertTrue("Expected substantial localized string table", enStrings.size >= 150)

        val missingInDe = enStrings.keys - deStrings.keys
        val extraInDe = deStrings.keys - enStrings.keys
        assertTrue("Missing German keys: $missingInDe", missingInDe.isEmpty())
        assertTrue("Extra German keys: $extraInDe", extraInDe.isEmpty())

        val missingInId = enStrings.keys - inStrings.keys
        val extraInId = inStrings.keys - enStrings.keys
        assertTrue("Missing Indonesian keys: $missingInId", missingInId.isEmpty())
        assertTrue("Extra Indonesian keys: $extraInId", extraInId.isEmpty())

        enStrings.forEach { (key, value) ->
            assertTrue("Empty English string for $key", value.isNotBlank())
            assertTrue("Empty German string for $key", deStrings[key].orEmpty().isNotBlank())
            assertTrue("Empty Indonesian string for $key", inStrings[key].orEmpty().isNotBlank())
        }
    }

    @Test
    fun localesConfig_declaresEnglishGermanAndIndonesian() {
        val resRoot = resolveResDirectory()
        val localesConfig = File(resRoot, "xml/locales_config.xml")
        assertTrue("Missing locales_config.xml", localesConfig.exists())

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(localesConfig)
        val nodes = doc.getElementsByTagName("locale")
        val locales = (0 until nodes.length).map { idx ->
            (nodes.item(idx) as Element).getAttribute("android:name")
        }.toSet()

        assertTrue("locales_config.xml must include en", "en" in locales)
        assertTrue("locales_config.xml must include de", "de" in locales)
        assertTrue("locales_config.xml must include in (Indonesian)", "in" in locales)
    }

    private fun resolveResDirectory(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate Android res directory from ${File(".").absolutePath}")
    }

    private fun parseStringResources(file: File): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = linkedMapOf<String, String>()
        for (i in 0 until nodes.length) {
            val element = nodes.item(i) as Element
            val name = element.getAttribute("name")
            map[name] = element.textContent
        }
        return map
    }
}
