package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.net.URI

/*
 * Data of the web interface (the same one as the VS Code extension, see resources/webview),
 * built from the "ahub --json" contract. No IDE class here: tested on its own.
 */

private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
private fun JsonObject.bool(key: String): Boolean = get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
private fun JsonObject.int(key: String): Int = get(key)?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
private fun JsonObject.arr(key: String): JsonArray = get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
private fun JsonArray.objects(): List<JsonObject> = filter(JsonElement::isJsonObject).map { it.asJsonObject }
private fun JsonArray.strings(): List<String> = filter(JsonElement::isJsonPrimitive).map { it.asString }
private fun strings(values: List<String>) = JsonArray().apply { values.forEach(::add) }

object WebModel {
    private val toolIds = setOf(
        "claude", "codex", "copilot", "cursor", "opencode", "antigravity", "codebuddy", "deepseek", "gemini", "junie", "kimi", "mistral", "qoder", "qwen", "trae", "zcode", "agent-skills",
    )

    private fun card(
        ref: String,
        name: String,
        description: String,
        meta: String,
        tools: List<String>,
        action: String,
        webUrl: String? = null,
        popularity: JsonObject? = null,
        title: String? = null,
        space: String? = null,
    ) =
        JsonObject().apply {
            addProperty("ref", ref)
            addProperty("name", name)
            title?.let { addProperty("title", it) }
            addProperty("description", description)
            addProperty("meta", meta)
            add("tools", strings(tools.filter { it in toolIds }))
            if (webUrl != null && Regex("^https?://").containsMatchIn(webUrl)) addProperty("webUrl", webUrl)
            space?.let { addProperty("space", it) }
            popularity?.entrySet()?.forEach { (k, v) -> add(k, v) }
            addProperty("action", action)
        }

    /** GitHub stars, ratings and installs given by an Agenteca catalog, only when there are some. */
    private fun popularity(r: JsonObject): JsonObject = JsonObject().apply {
        val stars = r.get("stars")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
        if (stars > 0) addProperty("stars", stars)
        val installs = r.get("installs")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt ?: 0
        if (installs > 0) addProperty("installs", installs)
        val rating = r.obj("rating")
        val average = rating?.get("average")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
        val count = rating?.int("count") ?: 0
        if (average != null && average in 1.0..5.0 && count > 0)
            add("rating", JsonObject().apply {
                addProperty("average", average)
                addProperty("count", count)
            })
    }

    /** Identity ahub gives to a package once installed, from its source in a catalog. */
    fun catalogIdentity(source: String): String {
        // A package of a private space: its source is already its identity.
        if (source.startsWith("space:")) return source.lowercase()
        val bare = source.substringBefore('#')
            .replace(Regex("^(https?|ssh)://([^/@]*@)?"), "")
            .replace(Regex("^git@([^/:]+):"), "$1/")
            .replace(Regex("^([^/:]+):\\d+/"), "$1/")
            // Followed by a folder, where a GitLab subgroup needs it to say where the repository ends.
            .replace(Regex("\\.git(?=/|$)"), "")
            .lowercase()
        if (Regex("^(\\.{0,2}/|~|[a-z]:)").containsMatchIn(bare)) return "local:$bare"
        return if (Regex("^[^/]*\\.[^/]*/").containsMatchIn(bare)) bare else "github.com/$bare"
    }

    /** What ahub takes to install a result of a search. */
    private fun catalogRef(r: JsonObject): String = r.str("reference") ?: "${r.str("name")}@${r.str("registry")}"

    /** Reference of an installed package, as ahub takes it back. */
    private fun installedRef(p: JsonObject): String = p.str("identity").orEmpty().removePrefix("local:")

    /**
     * Identity of the installed package a page is about. Never by name alone: a catalog may call it
     * otherwise (`finance-operations` for `operations`), and two of them may have the same name.
     */
    fun installedAs(list: JsonObject?, identity: String, ref: String? = null): String? =
        list?.arr("packages")?.objects().orEmpty()
            .firstOrNull { it.bool("direct") && (it.str("identity").equals(identity, ignoreCase = true) || installedRef(it) == ref) }
            ?.str("identity")

    /** What a package does in a few words, from its catalog: shown first, its name stays in small print. */
    private fun titleOf(o: JsonObject): String? = o.str("title")?.takeIf { it.isNotBlank() }

    /**
     * What a catalog says of a package: its clear name, its page on the site, and the reference under
     * which its page is opened from the catalog, so that every list leads to the same page.
     */
    class Entry(val ref: String, val title: String?, val webUrl: String?)

    /** The entries of a catalog, by identity of the package once installed. */
    fun entries(catalog: JsonObject?): Map<String, Entry> =
        catalog?.arr("results")?.objects().orEmpty()
            .mapNotNull { r ->
                if (r.str("name") == null) return@mapNotNull null
                r.str("source")?.let { catalogIdentity(it) to Entry(catalogRef(r), titleOf(r), r.str("webUrl")) }
            }
            .toMap()

    fun installedCards(list: JsonObject, entries: Map<String, Entry> = emptyMap()): JsonArray = JsonArray().apply {
        for (p in list.arr("packages").objects().filter { it.bool("direct") }) {
            val identity = p.str("identity") ?: ""
            val entry = entries[identity.lowercase()]
            add(
                card(
                    ref = entry?.ref ?: installedRef(p),
                    name = p.str("name") ?: identity,
                    description = Texts.t("web.managedFiles", p.arr("files").size() + p.arr("mergedFiles").size()),
                    meta = p.str("resolvedTag") ?: p.str("version") ?: p.str("commit")?.take(7) ?: "",
                    tools = p.arr("targets").strings(),
                    action = "remove",
                    title = entry?.title,
                ),
            )
        }
    }

    fun updateCards(outdated: JsonObject, entries: Map<String, Entry> = emptyMap()): JsonArray = JsonArray().apply {
        for (p in outdated.arr("packages").objects().filter { it.bool("outdated") }) {
            val identity = p.str("identity") ?: ""
            val entry = entries[identity.lowercase()]
            add(
                card(
                    ref = entry?.ref ?: identity,
                    name = p.str("name") ?: "",
                    description = Texts.t("row.latest", p.str("latest")),
                    meta = "${p.str("current")} → ${p.str("wanted")}",
                    tools = emptyList(),
                    action = "update",
                    title = entry?.title,
                ),
            )
        }
    }

    /** Catalog results; a package already installed (same source) is marked as such. */
    fun catalogCards(search: JsonObject, list: JsonObject?, tools: List<String>, usage: String? = null): JsonArray = JsonArray().apply {
        for (r in search.arr("results").objects()) {
            val rTools = r.arr("tools").strings()
            if (tools.isNotEmpty() && rTools.none { it in tools }) continue
            if (usage != null && usage !in r.arr("tags").strings()) continue
            val name = r.str("name") ?: continue
            add(
                card(
                    ref = catalogRef(r),
                    name = name,
                    description = r.str("description") ?: Texts.t("row.noDescription"),
                    // The name of a branch ("main") says nothing in the list.
                    meta = r.str("version")?.takeIf { it.any(Char::isDigit) } ?: "",
                    tools = rTools,
                    action = if (installedAs(list, catalogIdentity(r.str("source") ?: "")) != null) "installed" else "install",
                    webUrl = r.str("webUrl"),
                    popularity = popularity(r),
                    title = titleOf(r),
                    space = r.obj("space")?.str("name"),
                ),
            )
        }
    }

    /** What the private spaces of the user let them install, and how many results are left out for that. */
    fun limits(search: JsonObject?): JsonArray {
        val hidden = search?.int("hidden") ?: 0
        return strings(
            search?.arr("limits")?.objects().orEmpty().mapIndexed { i, limit ->
                when {
                    limit.str("rule") == "nothing" -> Texts.t("web.limitNothing", limit.str("name"))
                    i == 0 && hidden > 0 -> Texts.t("web.limitAccepted", limit.str("name")) + " " + Texts.t("web.limitHidden", hidden)
                    else -> Texts.t("web.limitAccepted", limit.str("name"))
                }
            },
        )
    }

    /** Who is signed in to the official catalog. */
    fun login(spaces: JsonObject?): String? =
        spaces?.arr("accounts")?.objects().orEmpty().sortedBy { it.str("registry") != "agenteca" }.firstOrNull()?.str("login")

    /** The site where the user has to sign in again, when there is one. */
    fun endedAt(spaces: JsonObject): String? =
        spaces.arr("accounts").objects().firstOrNull { it.get("expired")?.asBoolean == true }?.str("url")

    /** Where a code is entered, in words: GitHub, or the address of the site of a company. */
    fun codePlace(url: String): String =
        runCatching { URI(url).authority }.getOrNull().orEmpty().let { if (it == "github.com") "GitHub" else it.ifEmpty { url } }

    /** The account of the user: the official server first, then the others with their address. */
    fun accountView(data: JsonObject): JsonObject = JsonObject().apply {
        addProperty("signedIn", data.arr("accounts").objects().any { it.str("registry") == "agenteca" })
        data.arr("unread").strings().takeIf { it.isNotEmpty() }?.let { addProperty("problem", it.joinToString(" ")) }
        add(
            "accounts",
            JsonArray().apply {
                for (a in data.arr("accounts").objects().sortedBy { it.str("registry") != "agenteca" })
                    add(
                        JsonObject().apply {
                            addProperty("login", a.str("login") ?: "")
                            addProperty("url", a.str("url") ?: "")
                            a.str("registry")?.let { addProperty("registry", it) }
                            if (a.get("expired")?.asBoolean == true) addProperty("expired", true)
                            if (a.str("registry") != "agenteca") addProperty("where", a.str("url")?.replace(Regex("^https?://"), "") ?: "")
                        },
                    )
            },
        )
        add(
            "spaces",
            JsonArray().apply {
                for (s in data.arr("spaces").objects())
                    add(
                        JsonObject().apply {
                            addProperty("name", s.str("name") ?: "")
                            addProperty("role", if (s.str("role") == "admin") Texts.t("web.roleAdmin") else Texts.t("web.roleMember"))
                            addProperty(
                                "rule",
                                when (s.str("publicCatalog")) {
                                    "everything" -> Texts.t("web.ruleEverything")
                                    "accepted" -> Texts.t("web.ruleAccepted")
                                    else -> Texts.t("web.ruleNothing")
                                },
                            )
                            s.str("webUrl")?.takeIf { Regex("^https?://").containsMatchIn(it) }?.let { addProperty("webUrl", it) }
                        },
                    )
            },
        )
    }

    /** The packs for those who write code, which an IDE shows before the others. */
    val CODE_PACKS = listOf("development", "security", "cloud", "mobile", "data")

    /**
     * [data] with the entries of the public catalog in its list [key] sorted: those that [names] lists first and in
     * its order. The others follow as they were; those of a private space or of another catalog do not move.
     */
    fun putFirst(data: JsonObject, key: String, names: List<String>): JsonObject {
        fun movable(e: JsonObject) = e.str("registry") == "agenteca" && e.obj("space") == null
        val entries = data.arr(key).objects()
        val sorted = entries.filter(::movable).sortedBy { e -> names.indexOf(e.str("name") ?: "").let { if (it < 0) names.size else it } }.iterator()
        return data.deepCopy().apply { add(key, JsonArray().apply { entries.forEach { add(if (movable(it)) sorted.next() else it) } }) }
    }

    /** The packages of a pack in the order it shows them: what it installs, the other tasks, the software. */
    fun packNames(packs: JsonObject?): List<String> {
        val pack = packs?.arr("packs")?.objects()?.firstOrNull() ?: return emptyList()
        return packOrder(pack).mapNotNull { it.str("name") }
    }

    private fun packOrder(pack: JsonObject): List<JsonObject> =
        (pack.arr("packages").objects() + pack.arr("offered").objects()).partition { it.obj("choice")?.str("kind") != "app" }.let { (tasks, apps) -> tasks + apps }

    /** The packs of the catalogs, as lines of the list. */
    fun packCards(packs: JsonObject?): JsonArray = JsonArray().apply {
        for (p in packs?.arr("packs")?.objects().orEmpty()) {
            val name = p.str("name") ?: continue
            add(
                JsonObject().apply {
                    addProperty("ref", "$name@${p.str("registry")}")
                    addProperty("name", name)
                    addProperty("title", titleOf(p) ?: name)
                    addProperty("description", p.str("description") ?: "")
                    addProperty("count", p.int("count") + p.int("offeredCount"))
                },
            )
        }
    }

    /** The packages of a pack, those already installed marked as such: the tasks, then the software. */
    fun packView(pack: JsonObject, list: JsonObject?): JsonObject = JsonObject().apply {
        pack.str("description")?.let { addProperty("description", it) }
        pack.str("webUrl")?.takeIf { Regex("^https?://").containsMatchIn(it) }?.let { addProperty("webUrl", it) }
        val results = packOrder(pack)
        val cards = catalogCards(JsonObject().apply { add("results", JsonArray().apply { results.forEach(::add) }) }, list, emptyList())
        add(
            "items",
            JsonArray().apply {
                for ((c, result) in cards.objects().zip(results))
                    add(
                        JsonObject().apply {
                            for (key in listOf("ref", "name", "title", "description")) c.str(key)?.let { addProperty(key, it) }
                            val choice = result.obj("choice")
                            choice?.let { choiceText(this, it) }
                            addProperty("installed", c.str("action") == "installed")
                            addProperty("selected", choice?.get("selected")?.asBoolean ?: true)
                        },
                    )
            },
        )
    }

    /** How a pack names one of its packages: the task it does, or the software it connects to. */
    private fun choiceText(item: JsonObject, choice: JsonObject) {
        val called = item.str("title") ?: item.str("name") ?: ""
        val label = choice.str("label")
        val app = choice.str("kind") == "app"
        item.addProperty("group", if (app) "app" else "task")
        if (app) {
            item.addProperty("title", choice.str("brand") ?: called)
            item.addProperty("description", label ?: "")
        } else if (label != null && label != called) {
            // Named as the catalog does, the package keeps its description: its title is not said twice.
            item.addProperty("title", label)
            item.addProperty("description", called)
        }
    }

    /** Readable name of a use (tag): those of the official catalog are translated, any other is shown as written. */
    fun usageLabel(tag: String): String = when (tag) {
        "agent-building" -> Texts.t("usage.agentBuilding")
        "audio" -> Texts.t("usage.audio")
        "business" -> Texts.t("usage.business")
        "ci" -> Texts.t("usage.ci")
        "cloud" -> Texts.t("usage.cloud")
        "code-review" -> Texts.t("usage.codeReview")
        "data" -> Texts.t("usage.data")
        "deploy" -> Texts.t("usage.deploy")
        "design" -> Texts.t("usage.design")
        "development" -> Texts.t("usage.development")
        "documents" -> Texts.t("usage.documents")
        "finance" -> Texts.t("usage.finance")
        "git" -> Texts.t("usage.git")
        "legal" -> Texts.t("usage.legal")
        "marketing" -> Texts.t("usage.marketing")
        "mcp" -> Texts.t("usage.mcp")
        "mobile" -> Texts.t("usage.mobile")
        "open-source" -> Texts.t("usage.openSource")
        "productivity" -> Texts.t("usage.productivity")
        "refactoring" -> Texts.t("usage.refactoring")
        "security" -> Texts.t("usage.security")
        "testing" -> Texts.t("usage.testing")
        "web" -> Texts.t("usage.web")
        else -> tag.replace(Regex("[-_]+"), " ").trim().replaceFirstChar { it.uppercase() }
    }

    /** Uses (tags) of the results, most frequent first, then by name; at most [limit]. */
    fun usages(search: JsonObject?, limit: Int = 8): JsonArray {
        val counts = mutableMapOf<String, Int>()
        search?.arr("results")?.objects()?.forEach { r -> r.arr("tags").strings().toSet().forEach { counts[it] = (counts[it] ?: 0) + 1 } }
        return JsonArray().apply {
            counts.map { (tag, count) -> Triple(tag, usageLabel(tag), count) }
                .sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second })
                .take(limit)
                .forEach { (tag, label, count) ->
                    add(JsonObject().apply { addProperty("tag", tag); addProperty("label", label); addProperty("count", count) })
                }
        }
    }

    /** No catalog answered, so the list is empty for that reason alone: said plainly, the technical reason apart. */
    fun unreachable(search: JsonObject?): JsonObject? {
        val failures = search?.arr("failures")?.objects().orEmpty()
        if (failures.isEmpty() || search?.arr("results")?.isEmpty == false) return null
        return JsonObject().apply {
            addProperty("text", Texts.t("web.unreachable"))
            addProperty("note", Texts.t("web.unreachableNote"))
            addProperty("detail", failures.joinToString("\n") { it.str("message").orEmpty() })
            addProperty("again", Texts.t("web.tryAgain"))
        }
    }

    fun warnings(search: JsonObject?): JsonArray =
        strings(
            search?.arr("unread")?.strings().orEmpty() +
                (if (unreachable(search) != null) null else search?.arr("failures")?.objects()?.map { "${it.str("registry")}: ${it.str("message")}" }).orEmpty(),
        )

    private fun scan(scan: JsonObject?): JsonObject {
        val s = scan ?: JsonObject()
        val summary = s.obj("summary") ?: JsonObject()
        return JsonObject().apply {
            addProperty("blocked", s.bool("blocked"))
            addProperty("critical", summary.int("critical"))
            addProperty("warning", summary.int("warning"))
            add(
                "findings",
                JsonArray().apply {
                    for (f in gravestFirst(s))
                        add(
                            JsonObject().apply {
                                addProperty("severity", f.str("severity") ?: "")
                                addProperty("where", "${f.str("path")}:${f.int("line")}")
                                addProperty("message", f.str("message") ?: "")
                            },
                        )
                },
            )
        }
    }

    private fun run(kind: String, name: String, detail: String, service: Boolean = false) = JsonObject().apply {
        addProperty("kind", kind)
        addProperty("name", name)
        addProperty("detail", detail)
        // An online service: nothing starts on the computer. Its address may be in a variable.
        if (service) addProperty("service", true)
    }

    fun packageView(info: JsonObject, ref: String, installed: Boolean, webUrl: String?): JsonObject {
        val c = info.obj("contents") ?: JsonObject()
        val sections = listOf(
            "skills" to Texts.t("label.skills"),
            "agents" to Texts.t("label.agents"),
            "commands" to Texts.t("label.commands"),
            "instructions" to Texts.t("label.instructions"),
            "hooks" to Texts.t("label.hooks"),
            "mcpServers" to Texts.t("web.mcpServers"),
        )
        return JsonObject().apply {
            addProperty("ref", ref)
            addProperty("name", info.str("name") ?: ref)
            titleOf(info)?.let { addProperty("title", it) }
            info.str("version")?.let { addProperty("version", it) }
            info.str("description")?.let { addProperty("description", it) }
            info.str("license")?.let { addProperty("license", it) }
            addProperty("source", info.str("dep") ?: ref)
            info.str("commit")?.let { addProperty("commit", it) }
            (webUrl ?: info.str("webUrl"))?.takeIf { Regex("^https?://").containsMatchIn(it) }?.let { addProperty("webUrl", it) }
            info.obj("space")?.str("name")?.let { addProperty("space", it) }
            info.obj("refused")?.let {
                addProperty("refused", if (it.str("rule") == "nothing") Texts.t("web.refusedNothing", it.str("name")) else Texts.t("web.refusedAccepted", it.str("name")))
            }
            addProperty("installed", installed)
            add(
                "contents",
                JsonArray().apply {
                    for ((key, label) in sections) {
                        val items = c.arr(key).strings()
                        if (items.isNotEmpty()) add(JsonObject().apply { addProperty("label", label); add("items", strings(items)) })
                    }
                },
            )
            add(
                "runs",
                JsonArray().apply {
                    c.arr("hooks").strings().forEach { add(run("hook", it, Texts.t("web.hookDetail"))) }
                    for (m in info.arr("mcpServers").objects()) {
                        val command = m.str("command")?.let { cmd -> (listOf(cmd) + m.arr("args").strings()).joinToString(" ") } ?: m.str("url") ?: ""
                        add(run("mcp", m.str("name") ?: "", command))
                    }
                },
            )
            add("scan", scan(info.obj("scan")))
            add(
                "files",
                JsonArray().apply {
                    for (f in info.arr("files").objects())
                        add(
                            JsonObject().apply {
                                addProperty("path", f.str("path") ?: "")
                                addProperty("size", f.int("size"))
                                f.str("text")?.let { addProperty("text", it) }
                            },
                        )
                },
            )
        }
    }

    fun planView(kind: String, plan: JsonObject): JsonObject {
        val parsed = AhubJson.plan(plan)
        return JsonObject().apply {
            addProperty("kind", kind)
            addProperty("planHash", parsed.planHash)
            add("targets", strings(parsed.targets))
            add("write", JsonArray().apply { parsed.files.forEach { f -> add(JsonObject().apply { addProperty("path", f.path); addProperty("action", f.action) }) } })
            add("remove", JsonArray().apply { parsed.removals.forEach { f -> add(JsonObject().apply { addProperty("path", f.path); addProperty("conflict", f.action == "conflict") }) } })
            add("config", JsonArray().apply { parsed.configs.forEach { c -> add(JsonObject().apply { addProperty("path", c.path); addProperty("changes", c.changes.joinToString(", ")) }) } })
            // Once each, whatever the number of tools, without the servers left with no command and no address: they start and reach nothing.
            add("runs", JsonArray().apply {
                parsed.executables.filter { it.command.isNotBlank() }.groupBy { Triple(it.kind, it.name, it.command) }.values.forEach { same ->
                    val e = same.first()
                    add(run(if (e.kind == "hook") "hook" else "mcp", e.name, "${e.command} (${same.map { it.target }.distinct().joinToString(", ")}, ${e.detail})", e.kind == "mcp" && e.detail != "stdio"))
                }
            })
            add("scan", scan(plan.obj("scan")))
            add("conflicts", strings(parsed.conflicts))
            add("held", plan.arr("held"))
            add("notes", plan.arr("notes"))
            addProperty("empty", !parsed.hasChanges)
        }
    }

    private fun firstOf(files: List<String>, shown: Int = 3): String =
        if (files.size > shown) Texts.t("web.andMore", files.take(shown).joinToString(", "), files.size - shown) else files.joinToString(", ")

    /**
     * What the person can do about [failure]: without Node.js nothing works, and most people do not know
     * what it is. [download] is what this computer can receive, [percent] how far a download under way is.
     */
    fun fix(failure: Throwable?, percent: Int? = null, download: NodeDownload.Archive? = NodeDownload.available): JsonObject? =
        if (failure !is AhubException || !failure.code.startsWith("AHUB_NODE_")) null
        else JsonObject().apply {
            addProperty("text", Texts.t("web.openNode"))
            addProperty("url", "https://nodejs.org/en/download")
            addProperty("again", Texts.t("web.tryAgain"))
            if (download != null) {
                addProperty("get", Texts.t("web.downloadNode"))
                addProperty("note", Texts.t("web.downloadNodeNote", NodeDownload.version, NodeDownload.megabytes))
            }
            percent?.let { addProperty("busy", Texts.t("web.downloadingNode", it)) }
        }

    /** What looking again at the installed packages found, the dangerous ones first. */
    fun checkView(audit: JsonObject, entries: Map<String, Entry> = emptyMap()): JsonObject {
        val packages = audit.arr("packages").objects()
        // Nothing installed is not a check passed.
        if (packages.isEmpty()) return JsonObject().apply {
            addProperty("tone", "info")
            addProperty("text", Texts.t("web.checkNone"))
            add("notes", JsonArray())
            add("items", JsonArray())
        }
        val (bad, others) = packages.partition { it.bool("blocked") || it.has("withdrawn") }
        fun line(tone: String, text: String, detail: String? = null) = JsonObject().apply {
            addProperty("tone", tone)
            addProperty("text", text)
            detail?.let { addProperty("detail", it) }
        }
        return JsonObject().apply {
            addProperty("tone", if (bad.isEmpty()) "ok" else "danger")
            addProperty(
                "text",
                when {
                    bad.size == 1 -> Texts.t("web.checkBadOne")
                    bad.isNotEmpty() -> Texts.t("web.checkBad", bad.size)
                    packages.size == 1 -> Texts.t("web.checkOkOne")
                    else -> Texts.t("web.checkOk", packages.size)
                },
            )
            add("notes", strings(listOfNotNull(Texts.t("web.checkUnread").takeIf { audit.bool("unread") }, Texts.t("web.checkLimits").takeIf { bad.isEmpty() })))
            add(
                "items",
                JsonArray().apply {
                    for (p in bad + others) {
                        val dangerous = p in bad
                        val missing = p.arr("missing").strings()
                        val edited = p.arr("edited").strings()
                        val lines = JsonArray().apply {
                            if (p.has("withdrawn")) add(line("danger", Texts.t("web.checkWithdrawn")))
                            for (f in p.arr("findings").objects().filter { it.str("severity") == "critical" }.take(3)) {
                                val path = f.str("path") ?: ""
                                add(line("danger", f.str("message") ?: "", if (f.int("line") > 0) Texts.t("web.fileLine", path, f.int("line")) else path))
                            }
                            if (dangerous && !p.bool("direct")) add(line("info", Texts.t("web.checkAlong")))
                            if (missing.isNotEmpty()) add(line("warning", Texts.t("web.checkMissing"), firstOf(missing)))
                            if (edited.isNotEmpty()) add(line("info", Texts.t("web.checkEdited"), firstOf(edited)))
                        }
                        if (lines.isEmpty) continue
                        add(
                            JsonObject().apply {
                                addProperty("ref", p.str("identity") ?: "")
                                addProperty("name", p.str("name") ?: "")
                                entries[p.str("identity")?.lowercase()]?.title?.let { addProperty("title", it) }
                                add("lines", lines)
                                addProperty("removable", dangerous && p.bool("direct"))
                                addProperty("repairable", !dangerous && p.bool("direct") && missing.isNotEmpty())
                            },
                        )
                    }
                },
            )
        }
    }

    /** What to say of a check that nobody asked for: only a danger. */
    fun alertOf(check: JsonObject): String? = check.str("text").takeIf { check.str("tone") == "danger" }

    /** Texts of the web interface, in the language of the IDE (same keys as the VS Code extension). */
    fun strings(): JsonObject = JsonObject().apply {
        mapOf(
            "search" to Texts.t("web.search"),
            "explore" to Texts.t("web.explore"),
            "packsTab" to Texts.t("web.packsTab"),
            "noPack" to Texts.t("web.noPack"),
            "packText" to Texts.t("web.packText"),
            "packTasks" to Texts.t("web.packTasks"),
            "packApps" to Texts.t("web.packApps"),
            "packAppsText" to Texts.t("web.packAppsText"),
            "packSize" to Texts.t("web.packSize"),
            "installedTab" to Texts.t("tab.installed"),
            "updatesTab" to Texts.t("tab.updates"),
            "install" to Texts.t("action.install"),
            "installed" to Texts.t("web.installed"),
            "update" to Texts.t("action.update"),
            "remove" to Texts.t("action.remove"),
            "updateAll" to Texts.t("action.updateAll"),
            "check" to Texts.t("web.check"),
            "repair" to Texts.t("web.repair"),
            "refresh" to Texts.t("action.refresh"),
            "loading" to Texts.t("web.loading"),
            "noResult" to Texts.t("web.noResult"),
            "nothingInstalled" to Texts.t("empty.installed"),
            "upToDate" to Texts.t("empty.updates"),
            "seeOnAgenteca" to Texts.t("web.seeOnAgenteca"),
            "rated" to Texts.t("web.rated"),
            "ghStars" to Texts.t("web.ghStars"),
            "installCount" to Texts.t("web.installCount"),
            "overview" to Texts.t("web.overview"),
            "contents" to Texts.t("web.contents"),
            "security" to Texts.t("web.security"),
            "chooseFile" to Texts.t("web.chooseFile"),
            "notShown" to Texts.t("web.notShown"),
            "whatItInstalls" to Texts.t("web.whatItInstalls"),
            "whatRuns" to Texts.t("web.whatRuns"),
            "nothingRuns" to Texts.t("web.nothingRuns"),
            "nothingToReport" to Texts.t("web.nothingToReport"),
            "unusual" to Texts.t("web.unusual"),
            "blocked" to Texts.t("web.blocked"),
            "source" to Texts.t("web.source"),
            "license" to Texts.t("web.license"),
            "revision" to Texts.t("web.revision"),
            "beforeInstall" to Texts.t("web.beforeInstall"),
            "beforeUpdate" to Texts.t("web.beforeUpdate"),
            "beforeRemove" to Texts.t("web.beforeRemove"),
            "installNow" to Texts.t("web.installNow"),
            "updateNow" to Texts.t("web.updateNow"),
            "removeNow" to Texts.t("web.removeNow"),
            "planFor" to Texts.t("web.planFor"),
            "writes" to Texts.t("web.writes"),
            "deletes" to Texts.t("web.deletes"),
            "programs" to Texts.t("web.programs"),
            "services" to Texts.t("web.services"),
            "everyFile" to Texts.t("web.everyFile"),
            "planWrite" to Texts.t("web.planWrite"),
            "planRemove" to Texts.t("web.planRemove"),
            "planConfig" to Texts.t("web.planConfig"),
            "noScript" to Texts.t("web.noScript"),
            "cancel" to Texts.t("conflicts.cancel"),
            "conflicts" to Texts.t("web.conflicts"),
            "overwrite" to Texts.t("conflicts.overwrite"),
            "chooseTools" to Texts.t("tools.title"),
            "moreTools" to Texts.t("web.moreTools"),
            "everyTool" to Texts.t("web.everyTool"),
            "fewerTools" to Texts.t("web.fewerTools"),
            "noTool" to Texts.t("tools.none"),
            "continue" to Texts.t("web.continue"),
            "nothingToDo" to Texts.t("upToDate"),
            "hook" to Texts.t("web.hook"),
            "mcp" to Texts.t("label.mcpServer"),
            "tools" to Texts.t("web.tools"),
            "usagesTitle" to Texts.t("web.usagesTitle"),
            "allTools" to Texts.t("web.allTools"),
            "account" to Texts.t("web.account"),
            "accountText" to Texts.t("web.accountText"),
            "signIn" to Texts.t("web.signIn"),
            "signInPublic" to Texts.t("web.signInPublic"),
            "signInAgain" to Texts.t("web.signInAgain"),
            "signInEnded" to Texts.t("web.signInEnded"),
            "workAsk" to Texts.t("web.workAsk"),
            "workSignIn" to Texts.t("web.workSignIn"),
            "company" to Texts.t("web.company"),
            "companyText" to Texts.t("web.companyText"),
            "companyAsked" to Texts.t("web.companyAsked"),
            "companyAddress" to Texts.t("web.companyAddress"),
            "companyExample" to Texts.t("web.companyExample"),
            "signOut" to Texts.t("web.signOut"),
            "signedInAs" to Texts.t("web.signedInAs"),
            "signedInAt" to Texts.t("web.signedInAt"),
            "codeText" to Texts.t("web.codeText"),
            "openGitHub" to Texts.t("web.openGitHub"),
            "codeWait" to Texts.t("web.codeWait"),
            "spaces" to Texts.t("web.spaces"),
            "noSpace" to Texts.t("web.noSpace"),
            "readSpaces" to Texts.t("web.readSpaces"),
            "openSpace" to Texts.t("web.openSpace"),
            "fromSpace" to Texts.t("web.fromSpace"),
        ).forEach { (k, v) -> addProperty(k, v) }
    }
}
