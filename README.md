# Agenteca for JetBrains IDEs

Browse a catalog of AI agents, read what a package contains, install it and keep it up to date — for Claude Code, Codex, GitHub Copilot, Cursor and twelve more tools — from IntelliJ IDEA and the other JetBrains IDEs (2025.3 and later).

> Status: 0.12.0. Install it from the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/36194-agenteca). The signed `.zip` of each version is also attached to its GitHub release, for **Settings > Plugins > ⚙ > Install Plugin from Disk…**.

## Requirements

Node.js 20 or later on the computer. The plugin is a thin shell over the `ahub` command, which it includes: that copy runs with the Node.js of the machine, so nothing has to be installed from npm. The plugin finds Node.js in the `PATH` of the IDE and in the usual places (Homebrew, nvm, fnm, Volta, asdf, mise, the Windows installer); without it, the tool window says so and links to nodejs.org. Git must be available too, to install packages from their repositories.

To use another `ahub` (for example one installed with `npm install -g @agenteca/cli`), set its path in **Settings > Tools > Agenteca**.

## What it does

An **Agenteca** tool window, on the right, with the same interface as the VS Code extension, in the look of the catalog site:

- **Catalog** tab: a search field, filters by tool, and **Explore**, **Installed** and **Updates** views made of cards (icon, description, tools) with an Install, Update or Remove button.
- One closeable tab per **package** opened: what it installs, what it can run on your machine (hooks, MCP servers with their exact command), every file, the security check, and a link to its page on the catalog site. The plan of an installation, update or removal is shown and applied there.
- The **private space** of your company, once you signed in: **Sign in**, at the top of the tool window, shows a code to enter on GitHub, on agenteca.org with the Google or Microsoft account of your company, or on the site of your company if it has its own (enter its address). What the space shows you comes first in the list. If the space limits what can be installed from the public catalog, the rest is not shown, and its page says why. **Sign out** removes the sign-in from the computer.

The interface is drawn by the IDE's own browser (JCEF), from the files of `src/main/resources/webview` (built in `agenteca-vscode`, copied by `scripts/sync-webview.sh`). Colours and fonts come from the IDE theme. When the IDE cannot run JCEF, the plugin falls back to plain lists with the same actions and dialogs.

## Nothing is written without your agreement

1. The plugin asks `ahub` for the **plan** and shows it: files written or removed, configuration files modified, hooks and MCP servers with their exact command, result of the security scan.
2. You click **Apply this plan**, or you cancel.
3. `ahub` applies that exact plan; if the repository changed in between, it refuses.

- A package whose scan finds a **critical problem** cannot be installed from the plugin.
- A **file edited by hand** is only overwritten or deleted after a separate agreement, which lists those files.
- The content of a package is shown as **plain text**, never interpreted: the page writes every text from a package as text, loads nothing from the network, and only talks to the plugin, which runs `ahub` itself.

## Privacy

The plugin needs no account. `ahub` sends your searches to the catalog and, for the packages of an Agenteca catalog, anonymous counts of what is installed, removed or fails to install. It explains this the first time, sending nothing then, and you can turn it off: `ahub config set install-count off`, or the `DO_NOT_TRACK` variable. Details: [agenteca.org/privacy](https://agenteca.org/privacy).

## Languages

The plugin follows the language of the IDE: English, French, Spanish, Chinese and Hindi. It passes the same language to `ahub` (`AHUB_LANG`).

Texts live in `src/main/resources/messages/AgentecaBundle.properties` (English) and `AgentecaBundle_<language>.properties`. `TextsTest` fails when a text is missing from a language, has different placeholders, or is no longer used by the code.

## How it is built

| File | Purpose |
|---|---|
| `AhubModel.kt` | Reading of the `ahub --json` contract and text of the plan. No dependency on the platform. |
| `AhubCli.kt` | Building of the command lines |
| `Texts.kt` | Texts in the language of the IDE (plain `ResourceBundle`, testable without an IDE) |
| `AgentecaToolWindowFactory.kt` | Tool window; runs `ahub` with `GeneralCommandLine`; plain lists when JCEF is missing |
| `WebUi.kt` | JCEF pages of the web interface (catalog, package tabs) and their messages |
| `WebModel.kt` | Data of the web interface, built from the `ahub --json` contract. No dependency on the platform. |
| `AgentecaSettings.kt` | Settings |

The plugin bundles no library: Kotlin and Gson are those of the IDE.

## Checked, not checked

- Checked: compilation against IntelliJ IDEA 2025.3; the tests, including the included `ahub` run with the machine's Node.js on the IntelliJ platform, the reading of **real outputs** of `ahub` (`src/test/resources/fixtures`) and the completeness of the translations.
- Checked: JetBrains' plugin verifier (`verifyPlugin`) reports it compatible with IntelliJ IDEA 2025.3 (IU-253), with no use of deprecated, experimental or internal API.
- Checked: the web interface, in English, inside IntelliJ IDEA 2025.3 on Linux: catalog, packs, plan and installation, with the mouse. Not checked: the fallback lists (IDEs without JCEF), the settings, and the other languages inside the IDE.
- Not checked: IDEs other than IntelliJ IDEA, and macOS or Windows.

## Development

A JDK 21 is needed; if it is missing, Gradle downloads it.

```bash
./gradlew buildPlugin
```

The build includes `bundle/ahub.cjs` of the published `@agenteca/cli` package, whose version and integrity are pinned in `gradle.properties` (`ahubVersion`, `ahubIntegrity`). To try a local build of the CLI instead: `./gradlew buildPlugin -PahubBundle=../agenteca-cli/bundle/ahub.cjs`.

```bash
./gradlew check
```

```bash
./gradlew runIde
```

`./gradlew verifyPlugin` checks against the build IDE. With `-PverifyRecommended`, against every version recommended by JetBrains: tens of gigabytes to download, best kept for CI.

The first run downloads the IntelliJ platform (several gigabytes in Gradle's cache).

To update the reference outputs after a change of the CLI contract: run `ahub … --json` again and replace the files in `src/test/resources/fixtures`.

## Signing and releases

The plugin ID is `io.github.agenteca`; it can never change once published.

IDEs warn when a plugin is not signed by its author. The build signs the plugin when three environment variables are set: `CERTIFICATE_CHAIN`, `PRIVATE_KEY` and `PRIVATE_KEY_PASSWORD`. To create them, once, outside any repository:

```bash
mkdir -p ~/.agenteca-signing && cd ~/.agenteca-signing
```

```bash
openssl genpkey -aes-256-cbc -algorithm RSA -out private_encrypted.pem -pkeyopt rsa_keygen_bits:4096
```

```bash
openssl rsa -in private_encrypted.pem -out private.pem
```

```bash
openssl req -key private.pem -new -x509 -days 3650 -subj "/CN=Agenteca" -out chain.crt
```

Keep this folder private and backed up: losing the key means signing later versions with a new one.

Releases: pushing a tag `vX.Y.Z` runs `.github/workflows/release.yml`, which builds, verifies, signs (when the signing secrets are set) and attaches the `.zip` to the GitHub release. It also publishes to JetBrains Marketplace when the repository variable `PUBLISH_JETBRAINS` is `true` and the `PUBLISH_TOKEN` secret holds a Marketplace token. The very first version is uploaded by hand on plugins.jetbrains.com, as JetBrains requires.

## License

Apache-2.0.
