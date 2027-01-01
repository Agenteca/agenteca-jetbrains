package dev.agenteca

import com.google.gson.JsonObject

/**
 * Looks again at what is installed without being asked: at the start, when it changes, and from time
 * to time. Only a danger is said; the rest waits for the page of the check. Called from one thread.
 * [look] hands what it found, or null when it could not look. [say] is told of the danger there is, or null.
 */
class Watch(private val now: () -> Long = System::currentTimeMillis, private val look: ((JsonObject?) -> Unit) -> Unit, private val say: (String?) -> Unit) {
    private class Look(val what: String, val at: Long)

    private var last: Look? = null
    private var alert: String? = null

    /** To call each time the lists are read. */
    fun follow(list: JsonObject?) {
        val installed = list?.getAsJsonArray("packages")?.map { it.asJsonObject }.orEmpty()
        val what = installed.joinToString("\n") { "${it.get("identity")} ${it.get("commit")} ${it.get("version")}" }
        val before = last
        if (before?.what == what && alert == null && now() - before.at < SOUND_FOR) return
        val mine = Look(what, now())
        last = mine
        if (installed.isEmpty()) return tell(null)
        look { found ->
            if (last !== mine) return@look
            // Not looked at: it will be, the next time the lists are read.
            if (found == null) last = null else tell(WebModel.alertOf(WebModel.checkView(found)))
        }
    }

    private fun tell(said: String?) {
        if (said == alert) return
        alert = said
        say(said)
    }

    private companion object {
        /** How long what is installed is taken as still sound: a catalog may withdraw something in the meantime. */
        const val SOUND_FOR = 6 * 60 * 60 * 1000L
    }
}
