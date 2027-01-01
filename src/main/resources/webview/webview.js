"use strict";
(() => {
  // webview/main.ts
  var vscode = acquireVsCodeApi();
  var boot = JSON.parse(document.getElementById("boot").textContent);
  var s = boot.strings;
  var app = document.getElementById("app");
  var TOOLS = [
    { id: "claude", label: "Claude Code" },
    { id: "codex", label: "Codex" },
    { id: "copilot", label: "Copilot" },
    { id: "cursor", label: "Cursor" },
    { id: "opencode", label: "OpenCode" },
    { id: "antigravity", label: "Antigravity" },
    { id: "codebuddy", label: "CodeBuddy" },
    { id: "deepseek", label: "DeepSeek Harness" },
    { id: "gemini", label: "Gemini CLI" },
    { id: "junie", label: "Junie (JetBrains)" },
    { id: "kimi", label: "Kimi Code" },
    { id: "mistral", label: "Mistral Vibe" },
    { id: "qoder", label: "Qoder" },
    { id: "qwen", label: "Qwen Code" },
    { id: "trae", label: "TRAE" },
    { id: "zcode", label: "ZCode" },
    // Every other assistant that reads the shared folder `.agents/skills`: three names say it better than « others ».
    { id: "agent-skills", label: "Windsurf, Kiro, Zed\u2026" }
  ];
  var NAMED_TOOLS = TOOLS.filter((x) => x.id !== "agent-skills");
  var toolLabel = (id) => TOOLS.find((x) => x.id === id)?.label ?? id;
  var MAIN_TOOLS = ["claude", "codex", "copilot", "cursor", "gemini"];
  var allToolsOpen = false;
  function toolPills(selected, toggle, redraw) {
    const shown = allToolsOpen ? TOOLS : TOOLS.filter((tool) => MAIN_TOOLS.includes(tool.id) || selected.includes(tool.id));
    const hidden = TOOLS.length - shown.length;
    return h(
      "div",
      { class: "pills", role: "group", "aria-label": s.tools },
      ...shown.map(
        (tool) => h(
          "button",
          { class: "pill", "aria-pressed": String(selected.includes(tool.id)), onclick: () => toggle(tool.id) },
          h("span", { class: `dot ${tool.id}` }),
          tool.label
        )
      ),
      allToolsOpen || hidden > 0 ? h(
        "button",
        {
          class: "pill more",
          "aria-expanded": String(allToolsOpen),
          onclick: () => {
            allToolsOpen = !allToolsOpen;
            redraw();
          }
        },
        allToolsOpen ? s.fewerTools : `${s.moreTools} (${hidden})`
      ) : null
    );
  }
  function h(tag, props = {}, ...children) {
    const el = document.createElement(tag);
    for (const [k, v] of Object.entries(props)) {
      if (v === void 0 || v === false || v === null) continue;
      if (k === "class") el.className = String(v);
      else if (k === "style") el.style.cssText = String(v);
      else if (k.startsWith("on") && typeof v === "function")
        el.addEventListener(k.slice(2), v);
      else if (v === true) el.setAttribute(k, "");
      else el.setAttribute(k, String(v));
    }
    for (const c of children) if (c !== null && c !== void 0 && c !== false) el.append(c);
    return el;
  }
  function fill(el, ...children) {
    el.replaceChildren(
      ...children.filter((c) => c !== null && c !== void 0 && c !== false)
    );
  }
  function hue(name) {
    let n = 0;
    for (const ch of name) n = (n * 31 + ch.codePointAt(0)) % 360;
    return n;
  }
  function icon(name, large = false) {
    const words = name.split(/[-_.\s]+/).filter((w) => w && w.toLowerCase() !== "agenteca");
    const letters = words.slice(0, 2).map((w) => w[0].toUpperCase()).join("") || name.slice(0, 1).toUpperCase();
    const n = hue(name);
    return h(
      "span",
      {
        class: large ? "icon large" : "icon",
        "aria-hidden": "true",
        style: `background:linear-gradient(135deg,hsl(${n} 70% 48%),hsl(${(n + 40) % 360} 75% 45%))`
      },
      letters
    );
  }
  var dots = (tools) => NAMED_TOOLS.every((tool) => tools.includes(tool.id)) ? h(
    "span",
    { class: "dots all", title: TOOLS.map((tool) => tool.label).join(", ") },
    h("span", { class: "dot all" }),
    format(s.everyTool, String(NAMED_TOOLS.length))
  ) : h(
    "span",
    { class: "dots" },
    ...tools.map((t) => h("span", { class: `dot ${t}`, title: toolLabel(t) }))
  );
  var sidebar;
  var typing;
  function actionButton(card) {
    const send = (action) => (e) => {
      e.stopPropagation();
      vscode.postMessage({ type: "act", ref: card.ref, action });
    };
    if (card.action === "install")
      return h("button", { class: "mini accent", onclick: send("install") }, s.install);
    if (card.action === "update")
      return h("button", { class: "mini accent", onclick: send("update") }, s.update);
    if (card.action === "remove") return h("button", { class: "mini", onclick: send("remove") }, s.remove);
    return h("span", { class: "mini ok" }, `\u2713 ${s.installed}`);
  }
  var format = (message, ...args) => message.replace(/\{(\d+)\}/g, (_, i) => args[Number(i)] ?? "");
  function plural(message, n) {
    const [one, other = one] = message.split("|");
    const rules = new Intl.PluralRules(document.documentElement.lang || "en");
    return format(rules.select(n) === "one" ? one : other, String(n));
  }
  function popularity(card) {
    const lang = document.documentElement.lang || "en";
    const compact = new Intl.NumberFormat(lang, { notation: "compact", maximumFractionDigits: 1 });
    const out = [];
    if (card.rating) {
      const avg = new Intl.NumberFormat(lang, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(
        card.rating.average
      );
      const label = format(s.rated, avg, compact.format(card.rating.count));
      out.push(h("span", { class: "pop", title: label, "aria-label": label }, `\u2605 ${avg}`));
    }
    if (card.stars) {
      const label = format(s.ghStars, new Intl.NumberFormat(lang).format(card.stars));
      out.push(
        h("span", { class: "pop", title: label, "aria-label": label }, `\u2606 ${compact.format(card.stars)}`)
      );
    }
    if (card.installs) {
      const label = format(s.installCount, new Intl.NumberFormat(lang).format(card.installs));
      out.push(
        h("span", { class: "pop", title: label, "aria-label": label }, `\u2193 ${compact.format(card.installs)}`)
      );
    }
    return out;
  }
  function cardItem(card) {
    const open = () => vscode.postMessage({ type: "open", ref: card.ref });
    return h(
      "li",
      {},
      h(
        "div",
        {
          class: "item",
          role: "button",
          tabindex: "0",
          title: card.description,
          onclick: open,
          onkeydown: (e) => {
            if (e.key === "Enter" || e.key === " ") {
              e.preventDefault();
              open();
            }
          }
        },
        icon(card.name),
        h(
          "span",
          { class: "body" },
          h("b", {}, card.title ?? card.name),
          h("span", { class: "desc" }, card.description),
          h(
            "span",
            { class: "meta" },
            card.space && h("span", { class: "space" }, card.space),
            card.tools.length > 0 && dots(card.tools),
            [card.title && card.name, card.meta].filter(Boolean).join(" \xB7 "),
            ...popularity(card)
          )
        ),
        h("span", { class: "act" }, actionButton(card))
      )
    );
  }
  var packItem = (pack) => h(
    "li",
    {},
    h(
      "button",
      {
        class: "item",
        title: pack.description,
        onclick: () => vscode.postMessage({ type: "openPack", ref: pack.ref })
      },
      icon(pack.name),
      h(
        "span",
        { class: "body" },
        h("b", {}, pack.title),
        h("span", { class: "desc" }, pack.description),
        h("span", { class: "meta" }, plural(s.packSize, pack.count))
      )
    )
  );
  function usageChips(state) {
    return h(
      "div",
      { class: "usages" },
      h("p", { class: "usages-title" }, s.usagesTitle),
      h(
        "div",
        { class: "pills", role: "group", "aria-label": s.usagesTitle },
        ...(state.usages ?? []).map(
          (u) => h(
            "button",
            {
              class: "pill",
              "aria-pressed": String(state.usage === u.tag),
              onclick: () => vscode.postMessage({ type: "usage", tag: state.usage === u.tag ? void 0 : u.tag })
            },
            u.label,
            h("span", { class: "count" }, String(u.count))
          )
        )
      )
    );
  }
  var fixBlock = (fix) => fix.busy ? h("p", { class: "notice", role: "status" }, fix.busy) : h(
    "div",
    { class: "pad" },
    fix.note ? h("p", { class: "muted" }, fix.note) : null,
    h(
      "div",
      { class: "actions" },
      fix.get ? h(
        "button",
        { class: "btn accent", onclick: () => vscode.postMessage({ type: "getNode" }) },
        fix.get
      ) : null,
      h(
        "button",
        {
          class: fix.get ? "btn" : "btn accent",
          onclick: () => vscode.postMessage({ type: "openWeb", url: fix.url })
        },
        fix.text
      ),
      h("button", { class: "btn", onclick: () => vscode.postMessage({ type: "refresh" }) }, fix.again)
    )
  );
  var unreachableBlock = (u) => h(
    "div",
    { class: "pad", role: "alert" },
    h("p", {}, u.text),
    h("p", { class: "muted" }, u.note),
    h(
      "div",
      { class: "actions" },
      h("button", { class: "btn accent", onclick: () => vscode.postMessage({ type: "refresh" }) }, u.again)
    ),
    h("p", { class: "muted small" }, u.detail)
  );
  function renderSidebar(state) {
    sidebar = state;
    const active = document.activeElement?.id;
    const search = h("input", {
      id: "q",
      type: "search",
      placeholder: s.search,
      "aria-label": s.search,
      value: state.query,
      oninput: (e) => {
        window.clearTimeout(typing);
        const query = e.target.value;
        typing = window.setTimeout(
          () => vscode.postMessage({ type: "search", query, tools: state.tools }),
          300
        );
      }
    });
    const pills = toolPills(
      state.tools,
      (id) => {
        const tools = state.tools.includes(id) ? state.tools.filter((x) => x !== id) : [...state.tools, id];
        vscode.postMessage({ type: "search", query: search.value, tools });
      },
      () => renderSidebar(state)
    );
    const tab = (id, label, count) => h(
      "button",
      {
        role: "tab",
        "aria-selected": String(state.tab === id),
        onclick: () => vscode.postMessage({ type: "tab", tab: id })
      },
      label,
      count ? h("span", { class: "count" }, String(count)) : null
    );
    const list = {
      catalog: () => state.catalog.map(cardItem),
      packs: () => state.packs.map(packItem),
      installed: () => state.installed.map(cardItem),
      updates: () => state.updates.map(cardItem)
    }[state.tab]();
    const offline = state.tab === "installed" || state.loading ? void 0 : state.unreachable;
    const empty = {
      catalog: s.noResult,
      packs: s.noPack,
      installed: s.nothingInstalled,
      updates: s.upToDate
    }[state.tab];
    fill(
      app,
      h(
        "div",
        { class: "pad" },
        h(
          "div",
          { class: "account" },
          h(
            "button",
            {
              class: "link",
              title: s.account,
              onclick: () => vscode.postMessage({ type: "account" })
            },
            state.login ? format(s.signedInAs, state.login) : s.signIn
          )
        ),
        h("div", { class: "search" }, search),
        state.tab === "catalog" && pills,
        state.tab === "catalog" && (state.usages ?? []).length > 1 ? usageChips(state) : null,
        h(
          "div",
          { class: "tabs", role: "tablist" },
          tab("catalog", s.explore),
          tab("packs", s.packsTab),
          tab("installed", s.installedTab, state.installed.length),
          tab("updates", s.updatesTab, state.updates.length)
        )
      ),
      state.error && !state.fix?.busy ? h("p", { class: state.fix ? "notice" : "notice danger", role: "alert" }, state.error) : null,
      state.error && state.fix ? fixBlock(state.fix) : null,
      state.alert ? h(
        "div",
        { class: "notice danger", role: "status" },
        h("p", {}, state.alert),
        h("button", { class: "mini", onclick: () => vscode.postMessage({ type: "check" }) }, s.check)
      ) : null,
      offline ? unreachableBlock(offline) : null,
      ...state.warnings.map((w) => h("p", { class: "notice warning" }, w)),
      ...(state.tab === "catalog" || state.tab === "packs" ? state.limits : []).map(
        (l) => h("p", { class: "notice" }, l)
      ),
      state.tab === "updates" && state.updates.length > 1 ? h(
        "div",
        { class: "pad" },
        h(
          "button",
          { class: "mini accent wide", onclick: () => vscode.postMessage({ type: "updateAll" }) },
          s.updateAll
        )
      ) : null,
      state.tab === "installed" && state.installed.length > 0 ? h(
        "div",
        { class: "pad" },
        h("button", { class: "mini wide", onclick: () => vscode.postMessage({ type: "check" }) }, s.check)
      ) : null,
      state.loading && list.length === 0 ? h("p", { class: "muted pad" }, s.loading) : list.length === 0 ? (
        // Under an error, "No package found" would read as the reason.
        state.error || offline ? null : h("p", { class: "muted pad" }, empty)
      ) : h("ul", { class: "list" }, ...list)
    );
    if (active === "q") {
      search.focus();
      search.setSelectionRange(search.value.length, search.value.length);
    }
  }
  var panelTab = "overview";
  var selectedFile;
  var lastAction = "install";
  function scanBlock(scan) {
    const points = scan.findings.length;
    const tone = scan.blocked ? "danger" : scan.critical + scan.warning > 0 ? "warning" : "ok";
    return h(
      "div",
      { class: `notice ${tone}` },
      h("p", {}, scan.blocked ? s.blocked : points === 0 ? s.nothingToReport : plural(s.unusual, points)),
      points > 0 ? h(
        "ul",
        { class: "findings" },
        ...scan.findings.map((f) => h("li", {}, f.message, h("code", { class: "where" }, f.where)))
      ) : null
    );
  }
  function runsList(runs) {
    return runs.length === 0 ? h("p", { class: "muted" }, s.nothingRuns) : h(
      "ul",
      { class: "runs" },
      ...runs.map(
        (r) => h(
          "li",
          {},
          h("span", { class: "sign" }, r.kind === "hook" ? "\u26A1" : "\u25A3"),
          h(
            "div",
            {},
            h("b", {}, `${r.kind === "hook" ? s.hook : s.mcp} ${r.name}`),
            r.kind === "hook" ? h("span", { class: "muted" }, r.detail) : h("code", {}, r.detail)
          )
        )
      )
    );
  }
  var planWords = (kind) => ({
    add: { title: s.beforeInstall, apply: s.installNow },
    update: { title: s.beforeUpdate, apply: s.updateNow },
    remove: { title: s.beforeRemove, apply: s.removeNow }
  })[kind];
  function planSentences(plan) {
    const services = plan.runs.filter((r) => r.service);
    const lines = [
      [s.writes, plan.write.length + plan.config.length],
      [s.deletes, plan.remove.length],
      [s.programs, plan.runs.length - services.length],
      // The address of a service can be written in two ways, according to the tool.
      [s.services, new Set(services.map((r) => r.name)).size]
    ];
    return h(
      "ul",
      { class: "says" },
      ...lines.filter(([, n]) => n > 0).map(([text, n]) => h("li", {}, plural(text, n))),
      ...plan.notes.map((x) => h("li", {}, x)),
      plan.kind === "remove" ? null : h("li", {}, s.noScript)
    );
  }
  var planRunsOpen = false;
  var planFilesOpen = false;
  function planBlock(plan) {
    const section = (title, items) => items.length === 0 ? null : h(
      "section",
      {},
      h("h4", {}, `${title} (${items.length})`),
      h("ul", { class: "files-list" }, ...items)
    );
    const sign = { create: "+", update: "~", conflict: "!" };
    const words = planWords(plan.kind);
    const files = plan.write.length + plan.remove.length + plan.config.length;
    return h(
      "section",
      { class: "plan" },
      h("header", {}, h("b", {}, words.title)),
      ...plan.held.map((x) => h("p", { class: "notice warning" }, x)),
      plan.empty ? h("p", { class: "pad" }, s.nothingToDo) : h(
        "div",
        { class: "pad" },
        h("p", {}, h("b", {}, s.planFor), " ", plan.targets.map((x) => toolLabel(x)).join(", ")),
        planSentences(plan),
        plan.kind === "remove" ? null : scanBlock(plan.scan),
        plan.conflicts.length > 0 ? h(
          "div",
          { class: "notice warning" },
          h("p", {}, s.conflicts),
          h("ul", {}, ...plan.conflicts.map((c) => h("li", {}, h("code", {}, c)))),
          h(
            "button",
            { class: "mini", onclick: () => vscode.postMessage({ type: "overwrite" }) },
            s.overwrite
          )
        ) : null,
        plan.runs.length > 0 ? h(
          "details",
          {
            open: planRunsOpen,
            ontoggle: (e) => {
              planRunsOpen = e.target.open;
            }
          },
          h("summary", {}, `${s.whatRuns} (${plan.runs.length})`),
          runsList(plan.runs)
        ) : null,
        files > 0 ? h(
          "details",
          {
            open: planFilesOpen,
            ontoggle: (e) => {
              planFilesOpen = e.target.open;
            }
          },
          h("summary", {}, `${s.everyFile} (${files})`),
          section(
            s.planWrite,
            plan.write.map((f) => h("li", { class: f.action }, `${sign[f.action]} ${f.path}`))
          ),
          section(
            s.planRemove,
            plan.remove.map(
              (f) => h("li", { class: f.conflict ? "conflict" : "remove" }, `- ${f.path}`)
            )
          ),
          section(
            s.planConfig,
            plan.config.map((c) => h("li", { class: "update" }, `~ ${c.path} \u2014 ${c.changes}`))
          )
        ) : null
      ),
      h(
        "footer",
        {},
        h("button", { class: "btn", onclick: () => vscode.postMessage({ type: "cancel" }) }, s.cancel),
        !plan.empty && h(
          "button",
          {
            class: "btn accent",
            disabled: plan.scan.blocked || plan.conflicts.length > 0,
            onclick: () => vscode.postMessage({ type: "apply", planHash: plan.planHash })
          },
          words.apply
        )
      )
    );
  }
  function companyBox(account) {
    const address = h("input", {
      id: "company-address",
      required: true,
      maxlength: 500,
      autocomplete: "off",
      spellcheck: false,
      placeholder: s.companyExample,
      value: account.server ?? ""
    });
    return h(
      "section",
      {},
      h("h3", {}, s.company),
      h("p", {}, account.asked ? s.companyAsked : s.companyText),
      h(
        "form",
        {
          class: "field",
          onsubmit: (e) => {
            e.preventDefault();
            vscode.postMessage({ type: "signIn", server: address.value });
          }
        },
        h("label", { for: "company-address" }, s.companyAddress),
        address,
        h("button", { class: account.server === void 0 ? "btn" : "btn accent" }, s.signIn)
      )
    );
  }
  function accountBlock(account) {
    const post = (message) => () => vscode.postMessage(message);
    const code = account.code;
    return h(
      "div",
      {},
      h(
        "section",
        {},
        account.accounts.length === 0 && !code ? h("p", {}, s.accountText) : null,
        ...account.accounts.map(
          (a) => h(
            "div",
            { class: "row" },
            h(
              "div",
              {},
              h("b", {}, a.where ? format(s.signedInAt, a.login, a.where) : format(s.signedInAs, a.login)),
              a.expired ? h("p", {}, s.signInEnded) : null
            ),
            a.expired && !code ? h(
              "button",
              { class: "btn accent", onclick: post({ type: "signIn", server: a.url }) },
              s.signInAgain
            ) : null,
            h("button", { class: "btn", onclick: post({ type: "signOut", registry: a.registry }) }, s.signOut)
          )
        ),
        account.problem ? h("p", { class: "notice warning" }, account.problem) : null,
        code ? h(
          "div",
          {},
          h("p", {}, format(s.codeText, code.place)),
          h("p", { class: "code" }, code.text),
          h(
            "div",
            { class: "actions" },
            h(
              "button",
              { class: "btn accent", onclick: post({ type: "openGitHub" }) },
              `${format(s.openGitHub, code.place)} \u2197`
            ),
            h("button", { class: "btn", onclick: post({ type: "cancelSignIn" }) }, s.cancel)
          ),
          h("p", { class: "muted", role: "status" }, format(s.codeWait, code.place)),
          code.workToo ? h("p", {}, s.workAsk) : null,
          code.workToo ? h(
            "div",
            { class: "actions" },
            h("button", { class: "btn", onclick: post({ type: "workSignIn" }) }, s.workSignIn)
          ) : null
        ) : account.signedIn ? null : h(
          "div",
          { class: "actions" },
          account.accounts.length > 0 ? h("button", { class: "btn", onclick: post({ type: "signIn" }) }, s.signInPublic) : h(
            "button",
            { class: account.asked ? "btn" : "btn accent", onclick: post({ type: "signIn" }) },
            s.signIn
          )
        )
      ),
      code || account.server === void 0 && account.accounts.some((a) => a.where) ? null : companyBox(account),
      account.accounts.length > 0 ? h(
        "section",
        {},
        h("h3", {}, s.spaces),
        account.spaces.length === 0 ? h("p", {}, s.noSpace) : null,
        ...account.spaces.map(
          (space) => h(
            "div",
            { class: "row" },
            h(
              "div",
              {},
              h("b", {}, space.name),
              h("p", { class: "muted" }, `${space.role} \xB7 ${space.rule}`)
            ),
            space.webUrl ? h(
              "button",
              { class: "btn", onclick: post({ type: "openWeb", url: space.webUrl }) },
              `${s.openSpace} \u2197`
            ) : null
          )
        ),
        h(
          "div",
          { class: "actions" },
          h("button", { class: "btn", onclick: post({ type: "readSpaces" }) }, s.readSpaces)
        )
      ) : null
    );
  }
  function chooseToolsBlock() {
    const boxes = TOOLS.map((tool) => {
      const box = h("input", { type: "checkbox", value: tool.id, id: `tool-${tool.id}` });
      box.checked = boot.suggestedTools?.includes(tool.id) ?? false;
      return box;
    });
    return h(
      "section",
      { class: "plan" },
      h("header", {}, h("b", {}, s.chooseTools), h("span", { class: "muted" }, s.noTool)),
      h(
        "div",
        { class: "pad tools-choice" },
        ...TOOLS.map((tool, i) => h("label", { for: `tool-${tool.id}` }, boxes[i], ` ${tool.label}`))
      ),
      h(
        "footer",
        {},
        h("button", { class: "btn", onclick: () => vscode.postMessage({ type: "cancel" }) }, s.cancel),
        h(
          "button",
          {
            class: "btn accent",
            onclick: () => {
              const tools = boxes.filter((b) => b.checked).map((b) => b.value);
              if (tools.length > 0) vscode.postMessage({ type: "plan", action: lastAction, tools });
            }
          },
          s.continue
        )
      )
    );
  }
  var ticks = /* @__PURE__ */ new Map();
  var proposed = "";
  function checkBlock(check) {
    const act = (ref, action) => () => vscode.postMessage({ type: "act", ref, action });
    return h(
      "div",
      {},
      h("p", { class: `notice ${check.tone}`, role: "status" }, check.text),
      ...check.notes.map((note) => h("p", { class: "muted" }, note)),
      ...check.items.flatMap((item) => [
        h("h3", {}, item.title ?? item.name),
        ...item.lines.map(
          (l) => h(
            "div",
            { class: `notice ${l.tone}` },
            h("p", {}, l.text),
            l.detail ? h("p", {}, h("code", {}, l.detail)) : null
          )
        ),
        item.removable || item.repairable ? h(
          "div",
          { class: "actions" },
          item.repairable ? h("button", { class: "btn accent", onclick: act(item.ref, "update") }, s.repair) : null,
          item.removable ? h("button", { class: "btn", onclick: act(item.ref, "remove") }, s.remove) : null
        ) : null
      ])
    );
  }
  function packBlock(pack, redraw) {
    const now = pack.items.filter((i) => i.selected).map((i) => i.ref).join();
    if (now !== proposed) ticks.clear();
    proposed = now;
    const refs = pack.items.filter((i) => !i.installed && (ticks.get(i.ref) ?? i.selected)).map((i) => i.ref);
    const list = (items) => h(
      "ul",
      { class: "ticks" },
      ...items.map((item) => {
        const id = `tick-${pack.items.indexOf(item)}`;
        return h(
          "li",
          {},
          h("input", {
            type: "checkbox",
            id,
            checked: refs.includes(item.ref),
            disabled: item.installed,
            onchange: () => {
              ticks.set(item.ref, !refs.includes(item.ref));
              redraw();
              document.getElementById(id)?.focus();
            }
          }),
          h(
            "label",
            { for: id },
            h("b", {}, item.title ?? item.name),
            h("span", { class: "desc" }, item.description),
            item.installed ? h("span", { class: "note" }, `\u2713 ${s.installed}`) : null
          )
        );
      })
    );
    const apps = pack.items.filter((i) => i.group === "app");
    const tasks = pack.items.filter((i) => i.group !== "app");
    const apart = apps.length > 0;
    return h(
      "div",
      {},
      pack.description ? h("p", { class: "lead" }, pack.description) : null,
      h("p", { class: "muted" }, s.packText),
      apart && tasks.length > 0 ? h("h3", {}, s.packTasks) : null,
      tasks.length > 0 ? list(tasks) : null,
      apart ? h("h3", {}, s.packApps) : null,
      apart ? h("p", { class: "muted" }, s.packAppsText) : null,
      apart ? list(apps) : null,
      h(
        "div",
        { class: "actions" },
        h(
          "button",
          {
            class: "btn accent",
            disabled: refs.length === 0,
            onclick: () => {
              lastAction = "install";
              vscode.postMessage({ type: "plan", action: "install", refs });
            }
          },
          `${s.continue} (${refs.length})`
        ),
        pack.webUrl && h(
          "button",
          { class: "btn", onclick: () => vscode.postMessage({ type: "openWeb", url: pack.webUrl }) },
          `${s.seeOnAgenteca} \u2197`
        )
      )
    );
  }
  function renderPanel(state) {
    const pkg = state.pkg;
    const act = (action) => () => {
      lastAction = action;
      vscode.postMessage({ type: "plan", action });
    };
    const head = pkg ? h(
      "header",
      { class: "head" },
      icon(pkg.name, true),
      h(
        "div",
        {},
        h("h1", {}, pkg.title ?? pkg.name),
        h(
          "p",
          { class: "muted" },
          [pkg.title && pkg.name, pkg.version, pkg.license].filter(Boolean).join(" \xB7 ")
        ),
        pkg.space ? h("p", { class: "muted" }, format(s.fromSpace, pkg.space)) : null,
        !state.plan && !state.chooseTools && h(
          "div",
          { class: "actions" },
          pkg.installed && h("button", { class: "btn", onclick: act("remove") }, s.remove),
          !pkg.installed && !pkg.refused && h("button", { class: "btn accent", onclick: act("install") }, s.install),
          pkg.installed && !pkg.refused && h("button", { class: "btn", onclick: act("update") }, s.update),
          pkg.webUrl && h(
            "button",
            { class: "btn", onclick: () => vscode.postMessage({ type: "openWeb", url: pkg.webUrl }) },
            `${s.seeOnAgenteca} \u2197`
          )
        )
      )
    ) : h("header", { class: "head" }, h("h1", {}, state.title));
    const tabs = pkg ? h(
      "div",
      { class: "tabs", role: "tablist" },
      ...[
        ["overview", s.overview],
        ["files", `${s.contents} (${pkg.files.length})`],
        ["security", s.security]
      ].map(
        ([id, label]) => h(
          "button",
          {
            role: "tab",
            "aria-selected": String(panelTab === id),
            onclick: () => {
              panelTab = id;
              renderPanel(state);
            }
          },
          label
        )
      )
    ) : null;
    let body = null;
    if (state.account) body = accountBlock(state.account);
    if (state.check) body = checkBlock(state.check);
    if (state.pack) body = packBlock(state.pack, () => renderPanel(state));
    if (pkg && panelTab === "overview")
      body = h(
        "div",
        {},
        pkg.description ? h("p", { class: "lead" }, pkg.description) : null,
        h("h3", {}, s.whatItInstalls),
        h("ul", {}, ...pkg.contents.map((c) => h("li", {}, h("b", {}, c.label), " \u2014 ", c.items.join(", ")))),
        h("h3", {}, s.whatRuns),
        runsList(pkg.runs),
        h(
          "dl",
          { class: "facts" },
          h("dt", {}, s.source),
          h("dd", {}, h("code", {}, pkg.source)),
          pkg.commit ? h("dt", {}, s.revision) : null,
          pkg.commit ? h("dd", {}, h("code", {}, pkg.commit.slice(0, 12))) : null
        )
      );
    if (pkg && panelTab === "files") {
      const file = pkg.files.find((f) => f.path === selectedFile) ?? pkg.files.find((f) => f.text !== void 0);
      body = h(
        "div",
        { class: "files" },
        h(
          "ul",
          { class: "tree" },
          ...pkg.files.map(
            (f) => h(
              "li",
              {},
              h(
                "button",
                {
                  "aria-current": String(f.path === file?.path),
                  disabled: f.text === void 0,
                  onclick: () => {
                    selectedFile = f.path;
                    renderPanel(state);
                  }
                },
                f.path,
                f.text === void 0 ? ` (${s.notShown})` : ""
              )
            )
          )
        ),
        file?.text !== void 0 ? h("pre", {}, h("code", {}, file.text)) : h("p", { class: "muted" }, s.chooseFile)
      );
    }
    if (pkg && panelTab === "security")
      body = h("div", {}, scanBlock(pkg.scan), h("h3", {}, s.whatRuns), runsList(pkg.runs));
    const busy = state.busy ? h("p", { class: "notice", role: "status" }, state.busy) : null;
    fill(
      app,
      h(
        "main",
        { class: "panel" },
        head,
        state.account ? null : busy,
        state.error ? h(
          "p",
          { class: state.signIn || state.openFolder ? "notice" : "notice danger", role: "alert" },
          state.error
        ) : null,
        state.signIn ? h(
          "div",
          { class: "actions" },
          h(
            "button",
            { class: "btn accent", onclick: () => vscode.postMessage({ type: "signIn" }) },
            s.signIn
          )
        ) : null,
        state.error && state.openFolder ? h(
          "div",
          { class: "actions" },
          h(
            "button",
            { class: "btn accent", onclick: () => vscode.postMessage({ type: "openFolder" }) },
            s.openFolder
          )
        ) : null,
        pkg?.refused && !state.plan ? h("p", { class: "notice warning" }, pkg.refused) : null,
        state.done ? h("p", { class: "notice ok", role: "status" }, state.done) : null,
        state.chooseTools ? chooseToolsBlock() : null,
        state.plan ? planBlock(state.plan) : null,
        !state.plan && !state.chooseTools && tabs,
        !state.plan && !state.chooseTools && body,
        state.account ? busy : null
      )
    );
  }
  function draw(m) {
    if (m.type === "sidebar" && boot.mode === "sidebar") renderSidebar(m.state);
    if (m.type === "panel" && boot.mode === "panel") renderPanel(m.state);
  }
  var pressed;
  var later;
  var released = () => {
    window.clearTimeout(pressed);
    pressed = void 0;
    const m = later;
    later = void 0;
    if (m) draw(m);
  };
  window.addEventListener("pointerdown", (event) => {
    if (!(event.target instanceof Element) || !event.target.closest("button, a, label, .item")) return;
    window.clearTimeout(pressed);
    pressed = window.setTimeout(released, 1e3);
  });
  for (const end of ["pointerup", "pointercancel"])
    window.addEventListener(end, () => {
      if (pressed === void 0) return;
      window.clearTimeout(pressed);
      pressed = window.setTimeout(released, 0);
    });
  window.addEventListener("message", (event) => {
    if (pressed === void 0) draw(event.data);
    else later = event.data;
  });
  if (boot.mode === "sidebar" && !sidebar) fill(app, h("p", { class: "muted pad" }, s.loading));
  vscode.postMessage({ type: "ready" });
})();
