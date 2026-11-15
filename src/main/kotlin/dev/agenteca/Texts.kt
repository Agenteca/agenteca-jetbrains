package dev.agenteca

import java.util.Locale
import java.util.MissingResourceException
import java.util.ResourceBundle

/**
 * Texts of the plugin. English lives in `messages/AgentecaBundle.properties`; each translation in
 * `AgentecaBundle_<language>.properties` (fr, es, zh, hi). A key missing from a translation falls
 * back to English; `TextsTest` keeps the files complete.
 *
 * Plain `ResourceBundle`, with no IDE class involved, so that the model stays testable without an IDE.
 * The tool window sets [locale] to the language of the IDE when it opens.
 */
object Texts {
    const val BUNDLE = "messages.AgentecaBundle"
    val LANGUAGES = listOf("fr", "es", "zh", "hi")

    private val noFallback = ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
    private val placeholder = Regex("""\{(\d+)}""")

    @Volatile
    var locale: Locale = Locale.ENGLISH

    /** Language code to hand to ahub (AHUB_LANG), so that its own messages match the IDE. */
    val ahubLanguage: String get() = locale.language.ifEmpty { "en" }

    /** Text for [key] in the current language, with `{0}`, `{1}`… replaced by [args]. */
    fun t(key: String, vararg args: Any?): String {
        val pattern = try {
            ResourceBundle.getBundle(BUNDLE, locale, Texts::class.java.classLoader, noFallback).getString(key)
        } catch (e: MissingResourceException) {
            return key
        }
        if (args.isEmpty()) return pattern
        return placeholder.replace(pattern) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }
    }
}
