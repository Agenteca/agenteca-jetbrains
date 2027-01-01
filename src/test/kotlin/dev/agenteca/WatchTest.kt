package dev.agenteca

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Test

class WatchTest {
    private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
    private fun list(commit: String) = json("""{"packages":[{"identity":"github.com/a/pdf","name":"pdf","commit":"$commit"}]}""")

    @Test
    fun `looks once, again when something changes or after a while, and says only a danger`() {
        var now = 0L
        var looks = 0
        var found: JsonObject? = json("""{"packages":[{"identity":"github.com/a/pdf","name":"pdf","direct":true,"missing":["a"]}]}""")
        val said = mutableListOf<String?>()
        val watch = Watch({ now }, { done -> looks++; done(found) }, { said += it })
        watch.follow(null)
        assertEquals(0, looks)
        repeat(2) { watch.follow(list("1")) }
        assertEquals(1, looks)
        watch.follow(list("2"))
        assertEquals(2, looks)
        assertEquals(emptyList<String?>(), said)

        // Could not look: tries again the next time.
        now += 7 * 60 * 60 * 1000
        found = null
        watch.follow(list("2"))
        found = json("""{"packages":[{"identity":"github.com/a/pdf","name":"pdf","direct":true,"withdrawn":{"registry":"agenteca"}}]}""")
        repeat(2) { watch.follow(list("2")) }
        assertEquals(listOf<String?>("1 package has a serious problem: remove it."), said)
        watch.follow(json("""{"packages":[]}"""))
        assertEquals(null, said.last())
        assertEquals(2, said.size)
    }
}
