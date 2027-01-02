package dev.agenteca

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.wm.ToolWindow
import com.intellij.ui.JBColor
import com.intellij.ui.content.Content
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.ui.jcef.JBCefBrowserBase
import com.intellij.ui.jcef.JBCefJSQuery
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.Color
import java.awt.datatransfer.StringSelection
import java.util.concurrent.CompletableFuture
import javax.swing.JComponent

/*
 * Web interface of the tool window: the same catalog, package panel and plan as the VS Code
 * extension (resources/webview, copied by scripts/sync-webview.sh), shown by the IDE's own browser
 * (JCEF). Pages only receive data and send requests; ahub is run here, never by the page.
 */

private fun hex(c: Color) = String.format("#%02x%02x%02x", c.red, c.green, c.blue)

private fun resource(name: String): String =
    checkNotNull(WebPage::class.java.getResourceAsStream("/webview/$name")) { "missing webview/$name" }.reader(Charsets.UTF_8).use { it.readText() }

/** Colours and fonts of the IDE theme, under the names the shared style sheet expects. */
private fun themeCss(): String {
    val font = UIUtil.getLabelFont()
    val editorFont = EditorColorsManager.getInstance().globalScheme.editorFontName
    val vars = mapOf(
        "--vscode-foreground" to hex(UIUtil.getLabelForeground()),
        "--vscode-descriptionForeground" to hex(UIUtil.getContextHelpForeground()),
        "--vscode-widget-border" to hex(JBColor.border()),
        "--vscode-list-hoverBackground" to hex(JBUI.CurrentTheme.List.Hover.background(true)),
        "--vscode-input-background" to hex(UIUtil.getTextFieldBackground()),
        "--vscode-input-foreground" to hex(UIUtil.getTextFieldForeground()),
        "--vscode-focusBorder" to hex(JBUI.CurrentTheme.Focus.focusColor()),
        "--vscode-font-family" to "'${font.family}', system-ui, sans-serif",
        "--vscode-font-size" to "${font.size}px",
        "--vscode-editor-font-family" to "'$editorFont', monospace",
    )
    return ":root{${vars.entries.joinToString(";") { "${it.key}:${it.value}" }}}body{background:${hex(UIUtil.getPanelBackground())}}"
}

/** One JCEF page running the shared interface in [mode] ("sidebar" or "panel"). */
class WebPage(parent: Disposable, mode: String, private val onMessage: (JsonObject) -> Unit) {
    private val browser = JBCefBrowser()
    private val query = JBCefJSQuery.create(browser as JBCefBrowserBase)

    init {
        Disposer.register(parent, browser)
        Disposer.register(parent, query)
        query.addHandler { request ->
            val message = runCatching { JsonParser.parseString(request).asJsonObject }.getOrNull()
            if (message != null) ApplicationManager.getApplication().invokeLater { onMessage(message) }
            null
        }
        browser.loadHTML(html(mode))
    }

    val component: JComponent get() = browser.component

    private fun html(mode: String): String {
        val boot = JsonObject().apply {
            addProperty("mode", mode)
            add("strings", WebModel.strings())
            // In a JetBrains IDE, Junie is ticked in advance when no tool is detected in the project.
            add("suggestedTools", JsonArray().apply { add("junie") })
        }.toString().replace("<", "\\u003c")
        // The page talks to the plugin through a JCEF query, under the name the shared script expects.
        val bridge = "window.acquireVsCodeApi=function(){return{postMessage:function(m){var request=JSON.stringify(m);${query.inject("request")}}}};"
        val script = resource("webview.js").replace("</script", "<\\/script")
        val dark = if (JBColor.isBright()) "vscode-light" else "vscode-dark"
        return """<!doctype html><html lang="${Texts.ahubLanguage}"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'">
<style>${resource("webview.css")}</style><style>${themeCss()}</style></head>
<body class="$dark mode-$mode"><div id="app"></div>
<script>$bridge</script><script id="boot" type="application/json">$boot</script><script>$script</script></body></html>"""
    }

    /** Sends [message] to the page, which receives it as a window message. */
    fun post(message: JsonObject) {
        val cef = browser.cefBrowser
        cef.executeJavaScript("window.postMessage($message, '*');", cef.url, 0)
    }
}

/** Runs ahub off the UI thread, then hands the outcome back on the UI thread. */
private fun <T> offUi(work: () -> T, done: (Result<T>) -> Unit) {
    ApplicationManager.getApplication().executeOnPooledThread {
        val outcome = runCatching(work)
        ApplicationManager.getApplication().invokeLater { done(outcome) }
    }
}

/** Later, on the UI thread. */
private fun onUi(run: () -> Unit) = ApplicationManager.getApplication().invokeLater(run)

private fun errorText(e: Throwable): String = e.message ?: e.toString()

/** The page to open. [identity] is what the project calls the package, when it is installed. */
class OpenRequest(val ref: String, val title: String, val webUrl: String? = null, val action: String? = null, val identity: String? = null)

/** Catalog, installed packages and updates. */
class SidebarController(parent: Disposable, private val cli: AhubCli, private val files: ProjectFiles, private val moved: () -> Unit, private val getNode: ((Int) -> Unit, (Throwable?) -> Unit) -> Unit, private val open: (OpenRequest) -> Unit) {
    private val page = WebPage(parent, "sidebar", ::receive)
    private var tab = "catalog"
    private var query = ""
    private var tools: List<String> = emptyList()
    private var usage: String? = null
    private var usages = JsonArray()
    private var lastSearch: JsonObject? = null
    private var lastList: JsonObject? = null

    /** The whole catalog, read at the start: the names and the pages of the installed packages come from it. */
    private var entries: Map<String, WebModel.Entry> = emptyMap()
    private var loading = true
    private var error: String? = null
    private var failure: Throwable? = null

    /** How far the download of Node.js is, while there is one. */
    private var percent: Int? = null
    private var catalog = JsonArray()
    private var packs = JsonArray()
    private var installed = JsonArray()
    private var updates = JsonArray()
    private var warnings = JsonArray()

    /** No catalog answered: why the lists are empty. */
    private var unreachable: JsonObject? = null

    /** What the private spaces of the user let them install from the public catalog. */
    private var limits = JsonArray()
    private var login: String? = null
    private var loadId = 0

    /** Something installed is dangerous, or was withdrawn for that: said without being asked. */
    private var alert: String? = null
    private val watch = Watch(look = { found -> offUi({ cli.auditData() }) { found(it.getOrNull()) } }, say = { alert = it; post() })

    val component: JComponent get() = page.component

    private fun post() {
        val state = JsonObject().apply {
            addProperty("tab", tab)
            addProperty("query", query)
            add("tools", JsonArray().apply { tools.forEach(::add) })
            add("usages", usages)
            usage?.let { addProperty("usage", it) }
            addProperty("loading", loading)
            error?.let { addProperty("error", it) }
            WebModel.fix(failure, percent)?.let { add("fix", it) }
            add("catalog", catalog)
            add("packs", packs)
            add("installed", installed)
            add("updates", updates)
            add("warnings", warnings)
            unreachable?.let { add("unreachable", it) }
            add("limits", limits)
            login?.let { addProperty("login", it) }
            alert?.let { addProperty("alert", it) }
        }
        page.post(JsonObject().apply { addProperty("type", "sidebar"); add("state", state) })
    }

    fun load() {
        val id = ++loadId
        loading = true
        post()
        val q = query
        val t = tools
        // A search typed before the first list came: the installed ones need it for their clear names.
        val needsAll = q.isNotBlank() && entries.isEmpty()
        // What an IDE shows first when nothing is searched, read meanwhile; without it, the order of the catalog.
        val code = if (q.isBlank()) ApplicationManager.getApplication().executeOnPooledThread<JsonObject?> { runCatching { cli.packData("development@agenteca") }.getOrNull() } else null
        // The packs come last and may fail alone: the rest works without them.
        offUi({ if (files.reading()) onUi(moved); Triple(runCatching { cli.listData() }, runCatching { cli.outdatedData() }, runCatching { cli.searchData(q).let { found -> code?.get()?.let { WebModel.putFirst(found, "results", WebModel.packNames(it)) } ?: found } }) to (runCatching { WebModel.putFirst(cli.packsData(), "packs", WebModel.CODE_PACKS) }.getOrNull() to if (needsAll) runCatching { cli.searchData("") }.getOrNull() else null) to runCatching { cli.spacesData() }.getOrNull() }) { outcome ->
            if (id != loadId) return@offUi
            val (lists, account) = outcome.getOrThrow()
            val (read, others) = lists
            login = WebModel.login(account)
            val (packsRead, whole) = others
            val (list, outdated, search) = read
            packs = WebModel.packCards(packsRead)
            failure = listOf(list, outdated, search).mapNotNull { it.exceptionOrNull() }
                .firstOrNull { it !is AhubException || it.code != "NOT_FOUND" }
            error = failure?.let(::errorText)
            lastSearch = search.getOrNull()
            (if (q.isBlank()) lastSearch else whole)?.let { entries = WebModel.entries(it) }
            installed = list.getOrNull()?.let { WebModel.installedCards(it, entries) } ?: JsonArray()
            updates = outdated.getOrNull()?.let { WebModel.updateCards(it, entries) } ?: JsonArray()
            lastList = list.getOrNull()
            usages = WebModel.usages(lastSearch)
            if (usages.none { it.asJsonObject.get("tag")?.asString == usage }) usage = null
            catalog = lastSearch?.let { WebModel.catalogCards(it, lastList, t, usage) } ?: JsonArray()
            warnings = WebModel.warnings(search.getOrNull())
            unreachable = WebModel.unreachable(search.getOrNull())
            limits = WebModel.limits(search.getOrNull())
            loading = false
            post()
            watch.follow(lastList)
        }
    }

    /** Node.js, asked for by a click: the list comes by itself once it is there. */
    private fun downloadNode() {
        if (percent != null) return
        percent = 0
        post()
        getNode({ onUi { if (percent != null) { percent = it; post() } } }) { failed ->
            percent = null
            if (failed == null) return@getNode load()
            failure = failed
            error = errorText(failed)
            post()
        }
    }

    private fun card(ref: String): JsonObject? =
        (catalog + installed + updates).map { it.asJsonObject }.firstOrNull { it.get("ref")?.asString == ref }

    private fun receive(m: JsonObject) {
        when (m.get("type")?.asString) {
            "ready" -> load()
            "tab" -> {
                tab = m.get("tab")?.asString ?: tab
                post()
            }
            "search" -> {
                query = m.get("query")?.asString ?: ""
                tools = m.getAsJsonArray("tools")?.map { it.asString } ?: emptyList()
                load()
            }
            "refresh" -> load()
            "getNode" -> downloadNode()
            "usage" -> {
                usage = m.get("tag")?.takeIf { it.isJsonPrimitive }?.asString
                catalog = lastSearch?.let { WebModel.catalogCards(it, lastList, tools, usage) } ?: JsonArray()
                post()
            }
            "open", "act" -> {
                val ref = m.get("ref")?.asString ?: return
                val c = card(ref)
                val entry = entries.entries.firstOrNull { it.value.ref == ref }
                open(
                    OpenRequest(
                        ref,
                        title = (c?.get("title") ?: c?.get("name"))?.asString ?: ref,
                        webUrl = c?.get("webUrl")?.asString ?: entry?.value?.webUrl,
                        action = m.get("action")?.asString,
                        // Known from here, a package can be removed even when its page cannot be read.
                        identity = WebModel.installedAs(lastList, entry?.key ?: ref, ref),
                    ),
                )
            }
            "openPack" -> {
                val ref = m.get("ref")?.asString ?: return
                val title = packs.map { it.asJsonObject }.firstOrNull { it.get("ref")?.asString == ref }?.get("title")?.asString
                open(OpenRequest(PACK + ref, title ?: ref))
            }
            "account" -> open(OpenRequest(ACCOUNT, Texts.t("web.account")))
            "check" -> open(OpenRequest(CHECK, Texts.t("web.check")))
            "updateAll" -> open(OpenRequest(ALL_PACKAGES, Texts.t("title.updateAll"), action = "update"))
            "openWeb" -> m.get("url")?.asString?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(BrowserUtil::browse)
        }
    }

    companion object {
        const val ALL_PACKAGES = "*"

        /** Start of the reference of a pack, among those of the packages. */
        const val PACK = "pack:"

        /** The account of the user and their private spaces, in place of a package. */
        const val ACCOUNT = "account:"
        const val SIGN_IN = "signIn"

        /** What is installed, looked at again, in place of a package. */
        const val CHECK = "check:"
    }

    /** What the catalog says of the installed packages, by identity. */
    fun known(): Map<String, WebModel.Entry> = entries
}

/** What the tool window shows in a tab of its own. */
interface TabController {
    val component: JComponent
    fun open(action: String?)

    /** Someone signed in or out, or the packages of the project were changed elsewhere: what is shown may no longer be true. */
    fun readAgain() {}
}

/** The account of the user and their private spaces: signing in, signing out, looking for new spaces. */
class AccountController(parent: Disposable, private val cli: AhubCli, private val onChanged: () -> Unit) : TabController {
    /** A sign-in under way: the code shown to the user, until they agree or give up. */
    private class Signing(val server: String?) {
        val stopped = CompletableFuture<Unit>()
        var code: JsonObject? = null
    }

    private val page = WebPage(parent, "panel", ::receive)
    private val state = JsonObject().apply { addProperty("title", Texts.t("web.account")) }
    private var signing: Signing? = null

    /** The site of a company to sign in to, as the user typed it. */
    private var site: String? = null
    private var readId = 0

    override val component: JComponent get() = page.component

    init {
        Disposer.register(parent) { stop() }
    }

    private fun post() = page.post(JsonObject().apply { addProperty("type", "panel"); add("state", state) })

    private fun set(busy: String? = null, error: String? = null, account: JsonObject? = state.getAsJsonObject("account")) {
        for ((key, value) in listOf("busy" to busy, "error" to error)) if (value == null) state.remove(key) else state.addProperty(key, value)
        if (account != null) state.add("account", account)
        post()
    }

    /** To sign in, from a package that could not be read: goes back to the site where the sign-in has ended. */
    override fun open(action: String?) {
        if (action != SidebarController.SIGN_IN) return load()
        offUi({ cli.spacesData() }) { outcome -> signIn(outcome.getOrNull()?.let(WebModel::endedAt)) }
    }

    /** [ask]: every server signed in to is asked for spaces, not only those where there was one. */
    private fun load(ask: Boolean = false, done: () -> Unit = {}) {
        val id = ++readId
        set(busy = if (ask) Texts.t("web.readingSpaces") else Texts.t("web.loading"))
        offUi({ cli.spacesData(ask) }) { outcome ->
            if (id == readId)
                outcome.onSuccess { set(account = WebModel.accountView(it).withCode()) }.onFailure { set(error = errorText(it)) }
            done()
        }
    }

    private fun JsonObject.withCode() = apply {
        val code = signing?.code
        if (code == null) remove("code") else add("code", code)
        val server = site
        if (server == null) remove("server") else addProperty("server", server)
    }

    /**
     * Shows a code to enter on GitHub, or on the site of a company ([server]), then waits for the user.
     * [work]: with a Google or Microsoft account of their company.
     */
    private fun signIn(server: String? = null, work: Boolean = false) {
        stop()
        site = server
        val current = Signing(server)
        signing = current
        load {
            if (current.stopped.isDone) return@load
            set(busy = Texts.t("web.loading"))
            offUi({ cli.beginLogin(server, work) }) { begun ->
                if (current.stopped.isDone) return@offUi
                begun.onFailure { end(it) }.onSuccess { code ->
                    current.code = JsonObject().apply {
                        addProperty("text", code.text)
                        addProperty("url", code.url)
                        addProperty("place", WebModel.codePlace(code.url))
                        if (code.workToo) addProperty("workToo", true)
                    }
                    set(account = state.getAsJsonObject("account")?.withCode())
                    offUi({ cli.finishLogin(current.stopped, code.server) }) { finished ->
                        if (!current.stopped.isDone) finished.onFailure { end(it) }.onSuccess {
                            signing = null
                            site = null
                            load()
                            onChanged()
                        }
                    }
                }
            }
        }
    }

    private fun end(e: Throwable) {
        signing = null
        set(
            error = if (e is AhubException && e.code == "AUTH_REQUIRED") Texts.t("web.signInRefused") else errorText(e),
            account = state.getAsJsonObject("account")?.withCode(),
        )
    }

    /** Stops waiting for the user; also when the tab is closed. */
    private fun stop() {
        signing?.stopped?.complete(Unit)
        signing = null
        site = null
    }

    private fun receive(m: JsonObject) {
        when (m.get("type")?.asString) {
            "ready" -> post()
            "signIn" -> signIn(m.get("server")?.takeIf { it.isJsonPrimitive }?.asString?.trim())
            "workSignIn" -> signing?.let { signIn(it.server, work = true) }
            "cancelSignIn" -> {
                stop()
                load()
            }
            "openGitHub" -> signing?.code?.let { code ->
                CopyPasteManager.getInstance().setContents(StringSelection(code.get("text").asString))
                code.get("url").asString.takeIf { it.startsWith("https://") }?.let(BrowserUtil::browse)
            }
            "signOut" -> {
                val registry = m.get("registry")?.takeIf { it.isJsonPrimitive }?.asString
                offUi({ cli.logout(registry) }) { outcome ->
                    outcome.onFailure { set(error = errorText(it)) }.onSuccess {
                        load()
                        onChanged()
                    }
                }
            }
            "readSpaces" -> load(ask = true, done = onChanged)
            "openWeb" -> m.get("url")?.asString?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(BrowserUtil::browse)
        }
    }
}

/** What is installed, looked at again: known traps, files changed or gone, packages that the catalog withdrew. */
class CheckController(parent: Disposable, private val cli: AhubCli, private val known: () -> Map<String, WebModel.Entry>, private val act: (OpenRequest) -> Unit) : TabController {
    private val page = WebPage(parent, "panel", ::receive)
    private val state = JsonObject().apply { addProperty("title", Texts.t("web.check")) }
    private var readId = 0

    override val component: JComponent get() = page.component

    private fun post() = page.post(JsonObject().apply { addProperty("type", "panel"); add("state", state) })

    override fun open(action: String?) {
        val id = ++readId
        state.addProperty("busy", Texts.t("web.checking"))
        state.remove("error")
        post()
        offUi({ cli.auditData() }) { outcome ->
            if (id != readId) return@offUi
            state.remove("busy")
            outcome.onSuccess { state.add("check", WebModel.checkView(it, known())) }.onFailure { state.addProperty("error", errorText(it)) }
            post()
        }
    }

    override fun readAgain() = open(null)

    private fun receive(m: JsonObject) {
        when (m.get("type")?.asString) {
            "ready" -> post()
            "act" -> {
                val identity = m.get("ref")?.asString ?: return
                // Only a package that the page shows.
                val item = state.getAsJsonObject("check")?.getAsJsonArray("items")?.map { it.asJsonObject }?.firstOrNull { it.get("ref")?.asString == identity } ?: return
                val entry = known()[identity.lowercase()]
                act(
                    OpenRequest(
                        // The same page as from the lists.
                        entry?.ref ?: identity.removePrefix("local:"),
                        title = (item.get("title") ?: item.get("name")).asString,
                        webUrl = entry?.webUrl,
                        action = m.get("action")?.asString,
                        identity = identity,
                    ),
                )
            }
        }
    }
}

/** One package (or one pack: several packages, ticked): its content, then the plan of a change, applied only after approval of that exact plan. */
class PackageController(
    parent: Disposable,
    private val cli: AhubCli,
    private val files: ProjectFiles,
    request: OpenRequest,
    private val signIn: () -> Unit,
    private val onChanged: () -> Unit,
) : TabController {
    private val ref = request.ref
    private val title = request.title
    private val webUrl = request.webUrl
    private val page = WebPage(parent, "panel", ::receive)
    private val state = JsonObject().apply { addProperty("title", title) }
    private var kind = ChangeKind.ADD

    /** The tools picked for the current action; null when none was asked. */
    private var picked: List<String>? = null
    private var overwrite: List<String> = emptyList()

    /** Its plan is computed once the page is there and the package read. */
    private var pendingAction: String? = null
    private var ready = false
    private var read = false

    /** The plan is being applied: what changes in the project comes from here. */
    private var applying = false

    /** The project changed while this tab was busy, or showed a plan: it is read again once it is free. */
    private var behind = false

    /** What the project calls the package that is shown, whatever its catalog calls it. */
    private var identity: String? = request.identity

    /** In a pack, the packages left ticked. */
    private var chosen: List<String> = emptyList()

    override val component: JComponent get() = page.component

    private fun set(vararg changes: Pair<String, Any?>) {
        for ((k, v) in changes) when (v) {
            null -> state.remove(k)
            is String -> state.addProperty(k, v)
            is Boolean -> state.addProperty(k, v)
            is JsonObject -> state.add(k, v)
            else -> state.addProperty(k, v.toString())
        }
        page.post(JsonObject().apply { addProperty("type", "panel"); add("state", state) })
        // Later: an action may be about to start.
        if (behind) onUi { if (behind) readAgain() }
    }

    /** Something was asked on this tab, or a plan is shown: it is left alone. */
    private fun held() = state.has("plan") || state.has("busy") || pendingAction != null

    private fun fail(e: Throwable) {
        if (e is AhubException) e.notices.forEach(::notify)
        val signIn = e is AhubException && e.code == "AUTH_REQUIRED"
        set("busy" to null, "error" to if (signIn) Texts.t("web.signInNeeded") else errorText(e), "signIn" to if (signIn) true else null)
    }

    override fun readAgain() {
        if (ref == SidebarController.ALL_PACKAGES || applying) return
        behind = held()
        if (behind) return
        // “… is installed”, said of an earlier change, may have become false.
        state.remove("done")
        open(null)
    }

    private fun startPending() {
        if (!ready || !read) return
        pendingAction?.let { start(it) }
        pendingAction = null
    }

    /** Shows the package, then computes the plan of [action] if one was asked. */
    override fun open(action: String?) {
        pendingAction = action
        read = ref == SidebarController.ALL_PACKAGES
        if (read) return startPending()
        if (ref.startsWith(SidebarController.PACK)) return openPack()
        set("busy" to Texts.t("progress.readingPackage", title))
        offUi({ seen(); Pair(cli.infoData(ref), runCatching { cli.listData() }.getOrNull()) }) { outcome ->
            outcome.onSuccess { (info, list) ->
                val known = info.get("identity")?.asString
                val there = WebModel.installedAs(list, known ?: "", ref)
                identity = there ?: known
                set("busy" to null, "error" to null, "signIn" to null, "pkg" to WebModel.packageView(info, ref, there != null, webUrl))
            }.onFailure(::fail)
            read = true
            startPending()
        }
    }

    /** This tab may be the first to see a change of the project: it tells the lists and the other tabs. Off the UI thread. */
    private fun seen() {
        if (files.reading()) onUi(onChanged)
    }

    private fun openPack() {
        set("busy" to Texts.t("progress.readingPackage", title))
        offUi({ seen(); Pair(cli.packData(ref.removePrefix(SidebarController.PACK)), runCatching { cli.listData() }.getOrNull()) }) { outcome ->
            outcome.onSuccess { (data, list) ->
                val pack = data.getAsJsonArray("packs")?.firstOrNull()?.asJsonObject
                set("busy" to null, "error" to null, "pack" to pack?.let { WebModel.packView(it, list) })
            }.onFailure { e -> set("busy" to null, "error" to errorText(e)) }
        }
    }

    /** The pack that says how its packages are installed, when its catalog tells it. */
    private fun pack(): String? = ref.removePrefix(SidebarController.PACK).takeIf {
        state.getAsJsonObject("pack")?.getAsJsonArray("items")?.any { it.asJsonObject.has("group") } == true
    }

    private fun packages(): List<String> = when {
        ref.startsWith(SidebarController.PACK) -> chosen
        ref == SidebarController.ALL_PACKAGES -> emptyList()
        else -> listOf(if (kind == ChangeKind.ADD) ref else identity ?: ref)
    }

    /** Names of the packages of the plan; none when it is about all of them. */
    private fun titles(): List<String> {
        if (ref == SidebarController.ALL_PACKAGES) return emptyList()
        if (!ref.startsWith(SidebarController.PACK)) return listOf(title)
        val items = state.getAsJsonObject("pack")?.getAsJsonArray("items")?.map { it.asJsonObject }.orEmpty()
        return chosen.map { ref ->
            val item = items.firstOrNull { it.get("ref")?.asString == ref }
            (item?.get("title") ?: item?.get("name"))?.asString ?: ref
        }
    }

    private fun tools() = kind.tools(picked, AgentecaSettings.getInstance().tools)

    fun start(action: String, chosen: List<String>? = null) {
        val asked = when (action) {
            "update" -> ChangeKind.UPDATE
            "remove" -> ChangeKind.REMOVE
            else -> ChangeKind.ADD
        }
        // The tools picked for an installation are not those of a later update.
        if (chosen != null || asked != kind) picked = chosen
        kind = asked
        set("busy" to Texts.t("progress.planning", title), "error" to null, "done" to null, "chooseTools" to null)
        offUi({ cli.planData(kind, packages(), tools(), overwrite, pack()) }) { outcome ->
            outcome.onSuccess { plan -> set("busy" to null, "plan" to WebModel.planView(kind.command, plan)) }
                .onFailure { e ->
                    if (e is AhubException && e.code == "NO_TARGET") set("busy" to null, "plan" to null, "chooseTools" to true)
                    else fail(e)
                }
        }
    }

    private fun apply(planHash: String) {
        val plan = state.getAsJsonObject("plan") ?: return
        if (plan.get("planHash")?.asString != planHash || plan.getAsJsonObject("scan")?.get("blocked")?.asBoolean == true) return
        set("busy" to Texts.t("progress.title", title))
        applying = true
        offUi({ cli.applyData(kind, packages(), planHash, tools(), overwrite, pack()) }) { outcome ->
            applying = false
            outcome.onSuccess { applied ->
                behind = false
                overwrite = emptyList()
                applied.notices.forEach(::notify)
                state.getAsJsonObject("pkg")?.addProperty("installed", kind != ChangeKind.REMOVE)
                set("busy" to null, "plan" to null, "done" to PlanText.done(kind, titles()))
                if (state.has("pack")) openPack()
                onChanged()
            }.onFailure(::fail)
        }
    }

    /** Said once by ahub, whether it installed or failed: what it counts, with a way to turn it off at once. */
    private fun notify(notice: String) {
        NotificationGroupManager.getInstance().getNotificationGroup("Agenteca")
            .createNotification(notice, NotificationType.INFORMATION)
            .addAction(NotificationAction.createSimpleExpiring(Texts.t("notice.turnOff")) {
                offUi({ cli.setInstallCount(false) }) { }
            })
            .notify(null)
    }

    private fun receive(m: JsonObject) {
        when (m.get("type")?.asString) {
            "ready" -> {
                set()
                ready = true
                startPending()
            }
            "plan" -> {
                val pack = state.getAsJsonObject("pack")
                // Only packages of the pack that is shown.
                val known = pack?.getAsJsonArray("items")?.map { it.asJsonObject.get("ref").asString }.orEmpty()
                m.getAsJsonArray("refs")?.let { refs -> chosen = refs.map { it.asString }.filter { it in known } }
                if (pack == null || chosen.isNotEmpty())
                    start(m.get("action")?.asString ?: "install", m.getAsJsonArray("tools")?.map { it.asString })
            }
            "apply" -> m.get("planHash")?.asString?.let(::apply)
            "overwrite" -> {
                // Agreement to lose these files changes the plan: it is computed again and shown.
                overwrite = state.getAsJsonObject("plan")?.getAsJsonArray("conflicts")?.map { it.asString } ?: emptyList()
                start(kind.command.replace("add", "install"))
            }
            "signIn" -> signIn()
            "cancel" -> {
                overwrite = emptyList()
                set("plan" to null, "chooseTools" to null, "error" to null)
            }
            "openWeb" -> m.get("url")?.asString?.takeIf { it.startsWith("https://") || it.startsWith("http://") }?.let(BrowserUtil::browse)
        }
    }
}

/** The tool window with the web interface: the catalog, and one closeable tab per package opened. */
class AgentecaWebUi(private val toolWindow: ToolWindow, private val cli: AhubCli, private val files: ProjectFiles) {
    private val opened = mutableMapOf<String, Pair<Content, TabController>>()
    private lateinit var sidebar: SidebarController

    fun install() {
        val factory = ContentFactory.getInstance()
        sidebar = SidebarController(toolWindow.disposable, cli, files, { tabsReadAgain(null) }, { progress, done -> NodeDownload.inBackground(toolWindow.project, progress, done) }, ::openPackage)
        val main = factory.createContent(sidebar.component, Texts.t("tab.catalog"), false).apply { isCloseable = false }
        toolWindow.contentManager.addContent(main)
        files.onChange(::readAgain)
    }

    private fun readAgain() = readAgain(null)

    /** The sidebar and the open tabs are read again, but the tab of [by], which made the change. */
    private fun readAgain(by: String?) {
        sidebar.load()
        tabsReadAgain(by)
    }

    private fun tabsReadAgain(by: String?) {
        opened.filterKeys { it != by }.values.forEach { (_, tab) -> tab.readAgain() }
    }

    private fun signIn() = openPackage(OpenRequest(SidebarController.ACCOUNT, Texts.t("web.account"), action = SidebarController.SIGN_IN))

    private fun openPackage(request: OpenRequest) {
        val manager = toolWindow.contentManager
        val ref = request.ref
        opened[ref]?.let { (content, controller) ->
            manager.setSelectedContent(content)
            return controller.open(request.action)
        }
        val disposable = Disposer.newDisposable("Agenteca package $ref")
        Disposer.register(toolWindow.disposable, disposable)
        val controller = when (ref) {
            SidebarController.ACCOUNT -> AccountController(disposable, cli, ::readAgain)
            SidebarController.CHECK -> CheckController(disposable, cli, sidebar::known, ::openPackage)
            else -> PackageController(disposable, cli, files, request, ::signIn) { readAgain(ref) }
        }
        val content = ContentFactory.getInstance().createContent(controller.component, request.title, false).apply {
            isCloseable = true
            setDisposer {
                opened.remove(ref)
                Disposer.dispose(disposable)
            }
        }
        opened[ref] = content to controller
        manager.addContent(content)
        manager.setSelectedContent(content)
        controller.open(request.action)
    }
}
