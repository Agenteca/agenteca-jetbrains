package dev.agenteca

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import java.util.Properties

/** Keeps the translations complete: every text exists in every language, with the same placeholders. */
class TextsTest {
    private fun bundle(suffix: String): Properties = Properties().apply {
        val name = "/messages/AgentecaBundle$suffix.properties"
        val stream = checkNotNull(TextsTest::class.java.getResourceAsStream(name)) { "missing $name" }
        stream.reader(Charsets.UTF_8).use { load(it) }
    }

    private fun placeholders(text: String): List<String> = Regex("""\{\d+}""").findAll(text).map { it.value }.distinct().sorted().toList()

    @After
    fun reset() {
        Texts.locale = Locale.ENGLISH
    }

    @Test
    fun `every language translates every text`() {
        val english = bundle("")
        assertTrue(english.size > 60)
        for (language in Texts.LANGUAGES) {
            val translated = bundle("_$language")
            assertEquals("keys of $language", english.stringPropertyNames().sorted(), translated.stringPropertyNames().sorted())
            for (key in english.stringPropertyNames()) {
                val text = translated.getProperty(key)
                assertTrue("$language: $key is empty", text.isNotBlank())
                assertEquals("$language: placeholders of $key", placeholders(english.getProperty(key)), placeholders(text))
            }
        }
    }

    @Test
    fun `every text used by the code exists`() {
        val english = bundle("")
        val used = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }
            .flatMap { Regex("""Texts\.t\("([A-Za-z.]+)"""").findAll(it.readText()).map { m -> m.groupValues[1] } }
            .toSet()
        assertTrue(used.size > 60)
        assertEquals("texts used but not defined", emptyList<String>(), (used - english.stringPropertyNames()).sorted())
        assertEquals("texts defined but not used", emptyList<String>(), (english.stringPropertyNames() - used).sorted())
    }

    @Test
    fun `texts follow the current language and fall back to English`() {
        assertEquals("Update demo", Texts.t("title.update", "demo"))
        Texts.locale = Locale.FRENCH
        assertEquals("Mettre à jour demo", Texts.t("title.update", "demo"))
        assertEquals("fr", Texts.ahubLanguage)
        Texts.locale = Locale.forLanguageTag("zh-CN")
        assertEquals("更新 demo", Texts.t("title.update", "demo"))
        Texts.locale = Locale.forLanguageTag("hi-IN")
        assertEquals("demo अपडेट करें", Texts.t("title.update", "demo"))
        Texts.locale = Locale.GERMAN
        assertEquals("Update demo", Texts.t("title.update", "demo"))
        assertEquals("no.such.key", Texts.t("no.such.key"))
    }
}
