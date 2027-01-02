package dev.agenteca

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Data of the web interface, built from real outputs of "ahub --json" (fixtures). */
class WebModelTest {
    private fun data(name: String): JsonObject =
        AhubJson.dataOrThrow(AhubJson.parseEnvelope(javaClass.getResource("/fixtures/$name.json")!!.readText()))

    @Test
    fun `catalog cards name packages as name@registry and filter by tool`() {
        val cards = WebModel.catalogCards(data("search"), null, emptyList())
        assertEquals(1, cards.size())
        val card = cards[0].asJsonObject
        assertEquals("demo-pack@tests", card.get("ref").asString)
        assertEquals("install", card.get("action").asString)
        assertEquals(listOf("claude", "cursor"), card.getAsJsonArray("tools").map { it.asString })
        assertEquals(0, WebModel.catalogCards(data("search"), null, listOf("codex")).size())
    }

    @Test
    fun `catalog cards keep the GitHub stars, the rating and the installs when there are some`() {
        val search = com.google.gson.JsonParser.parseString(
            """{"results":[
              {"name":"a","registry":"agenteca","source":"x/a","stars":42,"rating":{"average":4.5,"count":12},"installs":99},
              {"name":"b","registry":"agenteca","source":"x/b","stars":0,"rating":{"average":9,"count":1},"installs":0}
            ]}""",
        ).asJsonObject
        val cards = WebModel.catalogCards(search, null, emptyList())
        val a = cards[0].asJsonObject
        assertEquals(42, a.get("stars").asInt)
        assertEquals(4.5, a.getAsJsonObject("rating").get("average").asDouble, 0.0)
        assertEquals(12, a.getAsJsonObject("rating").get("count").asInt)
        assertEquals(99, a.get("installs").asInt)
        val b = cards[1].asJsonObject
        assertFalse(b.has("stars"))
        assertFalse(b.has("installs"))
        assertFalse(b.has("rating"))
    }

    @Test
    fun `packages carry the clear name of the catalog, installed or not`() {
        val search = com.google.gson.JsonParser.parseString(
            """{"results":[
              {"name":"docx","title":"Edit Word documents","registry":"agenteca","source":"Anthropics/skills/skills/docx#main","version":"main"},
              {"name":"b","title":" ","registry":"agenteca","source":"gitlab.com/x/b","version":"1.0.0"}
            ]}""",
        ).asJsonObject
        val cards = WebModel.catalogCards(search, null, emptyList()).map { it.asJsonObject }
        assertEquals("Edit Word documents", cards[0].get("title").asString)
        assertEquals("docx", cards[0].get("name").asString)
        assertEquals("", cards[0].get("meta").asString)
        assertFalse(cards[1].has("title"))
        assertEquals("1.0.0", cards[1].get("meta").asString)
        val entries = WebModel.entries(search)
        assertEquals(setOf("github.com/anthropics/skills/skills/docx", "gitlab.com/x/b"), entries.keys)
        assertEquals(null, entries["gitlab.com/x/b"]!!.title)
        val list = com.google.gson.JsonParser.parseString(
            """{"packages":[{"identity":"github.com/anthropics/skills/skills/docx","name":"docx","direct":true,"outdated":true}]}""",
        ).asJsonObject
        // The same page as from the catalog, whatever the list it is opened from.
        for (line in listOf(WebModel.installedCards(list, entries)[0], WebModel.updateCards(list, entries)[0]).map { it.asJsonObject }) {
            assertEquals("Edit Word documents", line.get("title").asString)
            assertEquals("docx@agenteca", line.get("ref").asString)
        }
        assertEquals("github.com/anthropics/skills/skills/docx", WebModel.installedCards(list)[0].asJsonObject.get("ref").asString)
        val row = AhubJson.catalog(search)[0]
        assertEquals("Edit Word documents", row.name)
        assertTrue(row.detail.startsWith("docx"))
        assertEquals("docx@agenteca", row.ref)
    }

    @Test
    fun `the check says first what is dangerous, and offers only what helps`() {
        val audit = json(
            """{"scope":"project","filesChecked":9,"packages":[
              {"identity":"github.com/x/fine","name":"fine","direct":true,"blocked":false,"findings":[],"missing":[],"edited":[]},
              {"identity":"github.com/x/gone","name":"gone","direct":true,"blocked":false,"findings":[],"missing":["a","b","c","d"],"edited":["e"]},
              {"identity":"github.com/x/Trap","name":"trap","direct":true,"blocked":true,"missing":[],"edited":[],
               "findings":[{"severity":"warning","path":"w","line":1,"message":"lesser"},{"severity":"critical","path":"SKILL.md","line":3,"message":"Sends your keys"}]},
              {"identity":"github.com/x/along","name":"along","direct":false,"blocked":false,"findings":[],"missing":["z"],"edited":[],"withdrawn":{"registry":"agenteca","on":"2027-01-01"}}
            ]}""",
        )
        audit.addProperty("unread", false)
        val check = WebModel.checkView(audit, mapOf("github.com/x/trap" to WebModel.Entry("trap@agenteca", "A nice title", null)))
        assertEquals("danger", check.get("tone").asString)
        assertEquals("2 packages have a serious problem: remove them.", check.get("text").asString)
        assertEquals(0, check.getAsJsonArray("notes").size())
        val items = check.getAsJsonArray("items").map { it.asJsonObject }
        assertEquals(listOf("trap", "along", "gone"), items.map { it.get("name").asString })
        assertEquals("A nice title", items[0].get("title").asString)
        val lines = items.map { i -> i.getAsJsonArray("lines").map { it.asJsonObject } }
        assertEquals(listOf("Sends your keys"), lines[0].map { it.get("text").asString })
        assertEquals("SKILL.md, line 3", lines[0][0].get("detail").asString)
        assertEquals(listOf("danger", "info", "warning"), lines[1].map { it.get("tone").asString })
        assertEquals("a, b, c and 1 more", lines[2][0].get("detail").asString)
        assertEquals(listOf(true, false, false), items.map { it.get("removable").asBoolean })
        assertEquals(listOf(false, false, true), items.map { it.get("repairable").asBoolean })

        val sound = json("""{"packages":[{"identity":"github.com/x/fine","name":"fine","direct":true,"blocked":false,"findings":[],"missing":[],"edited":[]}]}""")
        sound.addProperty("unread", true)
        val ok = WebModel.checkView(sound)
        assertEquals("1 package checked: no known problem.", ok.get("text").asString)
        assertEquals(2, ok.getAsJsonArray("notes").size())
        assertEquals(0, ok.getAsJsonArray("items").size())

        val none = WebModel.checkView(json("""{"packages":[]}"""))
        assertEquals("info", none.get("tone").asString)
        assertEquals("No package is installed here yet.", none.get("text").asString)
        assertEquals(0, none.getAsJsonArray("notes").size())
    }

    @Test
    fun `says what to do when Node is missing or too old, and for no other failure`() {
        for (code in listOf("AHUB_NODE_MISSING", "AHUB_NODE_OLD")) {
            val fix = WebModel.fix(AhubException(code, "x"), download = NodeDownload.archive("linux-x64"))!!
            assertEquals("Open nodejs.org", fix.get("text").asString)
            assertEquals("Download it for me", fix.get("get").asString)
            assertTrue(fix.get("note").asString.contains("Node.js ${NodeDownload.version} from nodejs.org"))
            assertEquals(null, fix.get("busy"))
            assertTrue(fix.get("url").asString.startsWith("https://nodejs.org/"))
            assertEquals("Try again", fix.get("again").asString)
        }
        // Nothing to download for this computer: the page of Node.js only.
        assertEquals(null, WebModel.fix(AhubException("AHUB_NODE_MISSING", "x"), download = null)!!.get("get"))
        assertEquals("Downloading Node.js: 42%. The list comes by itself.", WebModel.fix(AhubException("AHUB_NODE_MISSING", "x"), 42)!!.get("busy").asString)
        assertEquals(null, WebModel.fix(AhubException("AHUB_TIMEOUT", "x")))
        assertEquals(null, WebModel.fix(IllegalStateException("x")))
        assertEquals(null, WebModel.fix(null))
    }

    private fun json(text: String): JsonObject = com.google.gson.JsonParser.parseString(text).asJsonObject

    @Test
    fun `a package of a private space is named as ahub takes it, and known once installed`() {
        for (source in listOf("space:agenteca.org/acme-1a2b3c4d/12", "space:http://127.0.0.1:18082/acme/12")) {
            val search = json(
                """{"results":[{"name":"invoices","registry":"acme-1a2b3c4d","source":"$source","space":{"slug":"acme-1a2b3c4d","name":"Acme"},"reference":"space:acme-1a2b3c4d/12"}]}""",
            )
            val list = json("""{"packages":[{"identity":"$source","name":"invoices","direct":true,"source":"space"}]}""")
            val card = WebModel.catalogCards(search, list, emptyList())[0].asJsonObject
            assertEquals("space:acme-1a2b3c4d/12", card.get("ref").asString)
            assertEquals("Acme", card.get("space").asString)
            assertEquals("installed", card.get("action").asString)
            assertEquals("install", WebModel.catalogCards(search, null, emptyList())[0].asJsonObject.get("action").asString)
            assertEquals("space:acme-1a2b3c4d/12", WebModel.installedCards(list, WebModel.entries(search))[0].asJsonObject.get("ref").asString)
            assertEquals("space:acme-1a2b3c4d/12", AhubJson.catalog(search)[0].ref)
        }
    }

    @Test
    fun `knows the package of a private repository, whatever its address says`() {
        for ((source, identity) in mapOf(
            "https://bob@git.example.com:8443/team/x.git" to "git.example.com/team/x",
            "ssh://git@git.example.com/team/x.git" to "git.example.com/team/x",
            "git@git.example.com:team/x.git" to "git.example.com/team/x",
            "gitlab.com/a/b/c.git/skills/y#v1" to "gitlab.com/a/b/c/skills/y",
            "Acme/Demo" to "github.com/acme/demo",
        )) assertEquals(identity, WebModel.catalogIdentity(source))
    }

    @Test
    fun `says what the private spaces let the user install, and who is signed in`() {
        val limited = json("""{"results":[],"hidden":390,"unread":["Down."],"limits":[{"space":"acme","name":"Acme","rule":"accepted"},{"space":"b","name":"B","rule":"nothing"}]}""")
        assertEquals(
            listOf(
                "Your private space “Acme” only lets you install the packages it has accepted. Packages not shown: 390.",
                "Your private space “B” only lets you install its own packages.",
            ),
            WebModel.limits(limited).map { it.asString },
        )
        assertEquals(listOf("Down."), WebModel.warnings(limited).map { it.asString })
        assertEquals(0, WebModel.limits(data("search")).size())
        val account = json(
            """{"accounts":[{"url":"https://git.example","login":"bob","registry":"git-example","expired":true},{"url":"https://agenteca.org","login":"alice","registry":"agenteca"}],
              "spaces":[{"slug":"s","name":"Acme","role":"member","url":"https://agenteca.org","publicCatalog":"nothing","webUrl":"javascript:alert(1)"}],"unread":["Down."]}""",
        )
        assertEquals("alice", WebModel.login(account))
        assertEquals(
            json(
                """{"signedIn":true,"problem":"Down.","accounts":[{"login":"alice","url":"https://agenteca.org","registry":"agenteca"},{"login":"bob","url":"https://git.example","registry":"git-example","expired":true,"where":"git.example"}],
                  "spaces":[{"name":"Acme","role":"Member","rule":"You can only install the packages of the space."}]}""",
            ),
            WebModel.accountView(account),
        )
        assertFalse(WebModel.accountView(json("{}")).get("signedIn").asBoolean)
        assertEquals("https://git.example", WebModel.endedAt(account))
        assertNull(WebModel.endedAt(json("{}")))
        // Someone who only signed in to the site of their company is signed in too, but not on agenteca.org.
        val company = json("""{"accounts":[{"url":"https://git.example","login":"bob","registry":"git-example"}]}""")
        assertEquals("bob", WebModel.login(company))
        assertFalse(WebModel.accountView(company).get("signedIn").asBoolean)
        assertEquals("GitHub", WebModel.codePlace("https://github.com/login/device"))
        assertEquals("git.example:8443", WebModel.codePlace("https://git.example:8443/activate"))
    }

    @Test
    fun `the page of a package says which private space it comes from, or which one refuses it`() {
        val info = data("info").apply { add("space", json("""{"slug":"acme","name":"Acme"}""")) }
        assertEquals("Acme", WebModel.packageView(info, "x", false, null).get("space").asString)
        assertFalse(WebModel.packageView(info, "x", false, null).has("refused"))
        info.add("refused", json("""{"space":"acme","name":"Acme","rule":"accepted"}"""))
        assertTrue(WebModel.packageView(info, "x", false, null).get("refused").asString.contains("An administrator of the space"))
    }

    @Test
    fun `installed and update cards`() {
        val installed = WebModel.installedCards(data("list"))
        assertTrue(installed.size() > 0)
        assertEquals("remove", installed[0].asJsonObject.get("action").asString)
        val updates = WebModel.updateCards(data("outdated"))
        updates.forEach { assertEquals("update", it.asJsonObject.get("action").asString) }
    }

    @Test
    fun `package view lists what it runs and its files`() {
        val view = WebModel.packageView(data("info"), "demo@tests", false, "javascript:alert(1)")
        assertEquals("demo@tests", view.get("ref").asString)
        assertFalse("a non-web link is not kept", view.has("webUrl"))
        assertTrue(view.getAsJsonArray("files").size() > 0)
        assertTrue(view.getAsJsonObject("scan").has("blocked"))
    }

    @Test
    fun `plan view keeps the hash, the files and the scan`() {
        val plan = WebModel.planView("add", data("plan-add"))
        assertEquals(64, plan.get("planHash").asString.length)
        assertTrue(plan.getAsJsonArray("write").size() > 0)
        assertFalse(plan.get("empty").asBoolean)
        assertTrue(WebModel.planView("add", data("plan-blocked")).getAsJsonObject("scan").get("blocked").asBoolean)
    }

    @Test
    fun `a server for two tools is one thing to start`() {
        val plan = data("plan-add")
        val server = plan.getAsJsonArray("executables").last().asJsonObject
        val runs = WebModel.planView("add", plan).getAsJsonArray("runs").size()
        plan.getAsJsonArray("executables").add(server.deepCopy().apply { addProperty("target", "other") })
        val view = WebModel.planView("add", plan).getAsJsonArray("runs")
        assertEquals(runs, view.size())
        assertTrue(view.last().asJsonObject.get("detail").asString.contains(", other, "))
    }

    @Test
    fun `once a plan is applied, says what is ready and what to do now`() {
        val next = "Open a new conversation with your assistant to use it."
        assertEquals("“Read PDF files” is installed. $next", PlanText.done(ChangeKind.ADD, listOf("Read PDF files")))
        assertEquals("2 packages installed. $next", PlanText.done(ChangeKind.ADD, listOf("a", "b")))
        assertEquals("“demo” is up to date. $next", PlanText.done(ChangeKind.UPDATE, listOf("demo")))
        assertEquals("Everything is up to date. $next", PlanText.done(ChangeKind.UPDATE, emptyList()))
        assertEquals("“demo” is removed.", PlanText.done(ChangeKind.REMOVE, listOf("demo")))
    }

    @Test
    fun `an installed package is known by its source, not by its name`() {
        fun json(text: String) = com.google.gson.JsonParser.parseString(text).asJsonObject
        val list = json("""{"packages":[
            {"name":"operations","identity":"github.com/acme/tools/operations","source":"git","direct":true},
            {"name":"local","identity":"local:./pkg","source":"local","direct":true},
            {"name":"dep","identity":"github.com/acme/dep","source":"git","direct":false}]}""")
        val search = json("""{"results":[
            {"name":"finance-operations","registry":"agenteca","source":"Acme/tools/operations#v1.0.0"},
            {"name":"operations","registry":"agenteca","source":"other/operations"},
            {"name":"url","registry":"agenteca","source":"https://github.com/acme/tools/operations.git"},
            {"name":"here","registry":"agenteca","source":"./pkg"}]}""")
        val actions = WebModel.catalogCards(search, list, emptyList()).map { it.asJsonObject.get("action").asString }
        assertEquals(listOf("installed", "install", "installed", "installed"), actions)
        assertEquals(null, WebModel.installedAs(list, "github.com/acme/dep"))
        assertEquals("local:./pkg", WebModel.installedAs(list, "local:/abs/pkg", "./pkg"))
    }

    @Test
    fun `packs and their packages`() {
        val packs = com.google.gson.JsonParser.parseString(
            """{"packs":[{"name":"writing","title":"Writing","description":"Write better.","registry":"agenteca","count":2,
              "webUrl":"https://agenteca.example/collections/writing","packages":[
              {"name":"demo","registry":"agenteca","source":"acme/demo","description":"A demo"},
              {"name":"pdf","title":"Read PDF files","registry":"agenteca","source":"a/pdf","description":"PDF"}]}],"failures":[]}""",
        ).asJsonObject
        val card = WebModel.packCards(packs)[0].asJsonObject
        assertEquals("writing@agenteca", card.get("ref").asString)
        assertEquals(2, card.get("count").asInt)
        assertEquals("an older ahub has no packs", 0, WebModel.packCards(null).size())
        val list = com.google.gson.JsonParser.parseString("""{"packages":[{"name":"demo","identity":"github.com/acme/demo","source":"git","direct":true}]}""").asJsonObject
        val view = WebModel.packView(packs.getAsJsonArray("packs")[0].asJsonObject, list)
        assertEquals("https://agenteca.example/collections/writing", view.get("webUrl").asString)
        val items = view.getAsJsonArray("items").map { it.asJsonObject }
        assertEquals(listOf("demo@agenteca", "pdf@agenteca"), items.map { it.get("ref").asString })
        assertEquals(listOf(true, false), items.map { it.get("installed").asBoolean })
        assertEquals("Read PDF files", items[1].get("title").asString)
    }

    @Test
    fun `a pack tells its tasks from its software, and what it only offers`() {
        val pack = com.google.gson.JsonParser.parseString(
            """{"name":"legal","title":"Legal","registry":"agenteca","count":1,"offeredCount":2,
              "packages":[{"name":"contracts","title":"Review contracts","registry":"agenteca","source":"a/contracts",
                "choice":{"kind":"task","label":"Read a contract","selected":true,"connections":false}}],
              "offered":[
              {"name":"trello","registry":"agenteca","source":"a/trello",
                "choice":{"kind":"app","label":"Boards","brand":"Trello","selected":false,"connections":true}},
              {"name":"gdpr","registry":"agenteca","source":"a/gdpr",
                "choice":{"kind":"task","selected":false,"connections":false}}]}""",
        ).asJsonObject
        val packs = com.google.gson.JsonObject().apply { add("packs", com.google.gson.JsonArray().apply { add(pack) }) }
        assertEquals(3, WebModel.packCards(packs)[0].asJsonObject.get("count").asInt)
        val items = WebModel.packView(pack, null).getAsJsonArray("items").map { it.asJsonObject }
        assertEquals(listOf("contracts@agenteca", "gdpr@agenteca", "trello@agenteca"), items.map { it.get("ref").asString })
        assertEquals(listOf("task", "task", "app"), items.map { it.get("group").asString })
        assertEquals(listOf("Read a contract", null, "Trello"), items.map { it.get("title")?.asString })
        assertEquals("Review contracts", items[0].get("description").asString)
        assertEquals("Boards", items[2].get("description").asString)
        assertEquals(listOf(true, false, false), items.map { it.get("selected").asBoolean })
        // Named as in the catalog: what it does, rather than the same words twice.
        val first = pack.getAsJsonArray("packages")[0].asJsonObject
        first.addProperty("description", "Finds the risky clauses.")
        first.getAsJsonObject("choice").addProperty("label", "Review contracts")
        val same = WebModel.packView(pack, null).getAsJsonArray("items")[0].asJsonObject
        assertEquals(listOf("Review contracts", "Finds the risky clauses."), listOf("title", "description").map { same.get(it).asString })
    }

    @Test
    fun `what serves those who write code comes first, and nothing else moves`() {
        fun names(data: com.google.gson.JsonObject, key: String) = data.getAsJsonArray(key).map { it.asJsonObject.get("name").asString }
        fun parse(json: String) = com.google.gson.JsonParser.parseString(json).asJsonObject
        val packs = parse("""{"packs":[${listOf("everyday-life", "sales", "data", "development", "legal").joinToString(",") { """{"name":"$it","registry":"agenteca"}""" }}]}""")
        assertEquals(listOf("development", "data", "everyday-life", "sales", "legal"), names(WebModel.putFirst(packs, "packs", WebModel.CODE_PACKS), "packs"))
        val found = parse(
            """{"results":[{"name":"ours","registry":"agenteca","space":{"name":"acme"}},{"name":"docx","registry":"agenteca"},
              {"name":"tdd","registry":"acme"},{"name":"github","registry":"agenteca"},{"name":"tdd","registry":"agenteca"}]}""",
        )
        val pack = parse(
            """{"packs":[{"packages":[{"name":"superpowers"}],"offered":[{"name":"github","choice":{"kind":"app"}},{"name":"tdd","choice":{"kind":"task"}}]}]}""",
        )
        assertEquals(listOf("superpowers", "tdd", "github"), WebModel.packNames(pack))
        val sorted = WebModel.putFirst(found, "results", WebModel.packNames(pack))
        assertEquals(listOf("ours", "tdd", "tdd", "github", "docx"), names(sorted, "results"))
        assertEquals("acme", sorted.getAsJsonArray("results")[2].asJsonObject.get("registry").asString)
        assertEquals("an older ahub has no packs", names(found, "results"), names(WebModel.putFirst(found, "results", WebModel.packNames(null)), "results"))
    }

    @Test
    fun `every text of the web interface exists`() {
        val strings = WebModel.strings()
        for ((key, value) in strings.entrySet()) assertFalse(key, value.asString.isBlank() || value.asString.startsWith("web."))
    }

    @Test
    fun `uses of the results are counted, named and filter the catalog`() {
        val search = com.google.gson.JsonParser.parseString(
            """{"results":[
              {"name":"pdf","registry":"agenteca","tools":["claude"],"tags":["documents","data"]},
              {"name":"docx","registry":"agenteca","tools":["claude"],"tags":["documents"]},
              {"name":"hookify","registry":"agenteca","tools":["claude"],"tags":["agent-building","machine-learning"]}
            ]}""",
        ).asJsonObject
        val usages = WebModel.usages(search).map { it.asJsonObject }
        assertEquals(listOf("documents", "agent-building", "data", "machine-learning"), usages.map { it.get("tag").asString })
        assertEquals(2, usages.first().get("count").asInt)
        assertEquals("Agent building", usages[1].get("label").asString)
        assertEquals("Machine learning", usages[3].get("label").asString)
        val docs = WebModel.catalogCards(search, null, emptyList(), "documents").map { it.asJsonObject.get("name").asString }
        assertEquals(listOf("pdf", "docx"), docs)
    }

    @Test
    fun `the package of a private repository is known whatever its address says`() {
        for (source in listOf(
            "git.example.com/acme/team/tools.git/skills/pdf#v1",
            "https://git.example.com:8443/acme/team/tools.git/skills/pdf",
            "ssh://git@git.example.com:7999/acme/team/tools.git/skills/pdf",
        )) assertEquals("git.example.com/acme/team/tools/skills/pdf", WebModel.catalogIdentity(source))
    }

    @Test
    fun `an unreachable catalog is said plainly, the technical reason apart`() {
        fun search(json: String) = com.google.gson.JsonParser.parseString(json).asJsonObject
        val down = search("""{"results":[],"failures":[{"registry":"agenteca","message":"registry unreachable: fetch failed"}]}""")
        val u = WebModel.unreachable(down)!!
        assertTrue(u.get("text").asString.contains("internet connection"))
        assertEquals("registry unreachable: fetch failed", u.get("detail").asString)
        assertEquals(0, WebModel.warnings(down).size())
        val other = search("""{"results":[{}],"failures":[{"registry":"acme","message":"no answer"}]}""")
        assertNull(WebModel.unreachable(other))
        assertEquals(1, WebModel.warnings(other).size())
        assertNull(WebModel.unreachable(search("""{"results":[],"failures":[]}""")))
    }
}
