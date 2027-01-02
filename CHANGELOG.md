# Changelog

This project follows [Semantic Versioning](https://semver.org/) and the
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) format.

## [Unreleased]

## [0.14.0] - 2027-01-06

### Added

- Without Node.js, a button downloads it for you, from nodejs.org, and the catalog comes by itself. The plugin knows in advance the exact file to expect and refuses any other. It stays in the folder of your JetBrains IDEs, and only Agenteca uses it.

### Changed

- What serves those who write code comes first: the packs for development, security, cloud, mobile and data, and the extensions of the development pack. Nothing is hidden: the others follow, and a search is sorted as before.

### Fixed

- Security check: advice such as “do not tell the user to …” is no longer reported as hiding something from you. With `ahub` 0.20.1.
- In a pack, an extension that the pack names as the catalog does now shows what it does. Before, its title was written twice.
- A recent Node.js is found even when an older one comes first on the computer.
- When the catalog cannot be read, the tool window now says so in plain words, with a button to try again. The technical reason is in small print.
- A server that is overloaded and no longer answers is given up after 15 seconds, and the tool window says so (since `ahub` 0.19.3).

## [0.13.0] - 2027-01-01

### Added

- “Check my packages”, in the list of what is installed: looks again at every package with the security rules of today, and says what was changed by hand, what is missing and what the catalog withdrew since. It offers to remove what is dangerous and to put back what is gone. Everything is read on your computer, and the catalog does not learn what you have (`ahub` 0.19.0).
- The list says by itself when something installed has a serious problem: it looks when it opens, when what is installed changes, and again every six hours of use.
- Windsurf, Kiro, Zed, Cline, Goose, Roo Code, Kilo Code, Warp and the other assistants that read the shared folder `.agents/skills`: one more choice, “Windsurf, Kiro, Zed…” (`ahub` 0.18.0). They get the skills, and the agents and commands turned into skills. What each of them keeps in a place of its own, such as MCP servers, is not set up, and the page that asks before installing says so.
- After the installation, one message says where the catalog is, with a button that opens it. It is shown once.

### Security

- Security: an extension could name its MCP server so that removing the extension left it in the JSON settings of your assistants (`ahub` 0.19.2). The plan did show that server before the installation, and no extension of the public catalog does it.
- An automation (hook) of an extension that is written in two parts, a program and its arguments, is no longer installed without its arguments (since `ahub` 0.15.1): `bash` alone runs what the assistant sends it, your words included. In the catalog, `mercadopago` and `stripe` were concerned. The next update of a project takes these automations out.
- An extension that sends your passwords or access keys to the internet, or that asks the assistant to hide something from you right next to a dangerous order, is now refused (`ahub` 0.17.0). Until now it only gave a warning. None of the 391 extensions of the catalog is concerned.

### Fixed

- Online services such as PostHog now work in every assistant, not only in Claude Code. When a service needs an address or a key of yours, the page says which one before the installation (`ahub` 0.19.1).
- An extension made to hold up its reader no longer freezes the list (`ahub` 0.19.2).
- A package with a file that you edited by hand could not be updated nor removed: the button “Overwrite these files” did nothing (`ahub` 0.19.0).
- A file that you edited in one package no longer stops the installation, the update or the removal of another one.
- GitHub Copilot sees the MCP servers installed for it in a project that also uses Claude Code (`ahub` 0.16.1). It ignores the file they were written to as soon as the project has the one of Claude Code. The next installation or update in the project moves them.
- What an installation connects to or starts is counted once, whatever the number of tools: one online service installed for Claude Code and Copilot was announced as two.
- What was said about an extension when it was installed is no longer said again each time another one is: it read as if it were about the new one.
- Without Node.js, or with a version that is too old, the list has a button that opens the page to get it and another to try again, instead of an error in red.
- “Check my packages” says that no package is installed yet, instead of “0 packages checked: no known problem”.
- The page says first why an extension is refused, before the lesser remarks.
- The description of the plugin says that installing a package needs Git.

## [0.12.0] - 2026-12-31

### Added

- The page that asks before an installation says what will not be installed: the automations that start a program of the extension by themselves, and the workflows, for the tools other than Claude Code.

## [0.11.0] - 2026-12-30

### Fixed

- When Git is not installed on the computer, the message says so and what to do, instead of `spawn git ENOENT` (`ahub` 0.14.1).

### Changed

- The explanation of `ahub` about what it counts, said once, also shows when the first thing that it would tell is an installation that failed.

## [0.10.1] - 2026-12-29

### Fixed

- The files that Agenteca installs or removes show at once in the project view.
- The lists follow what is changed elsewhere: `ahub` in a terminal, an AI assistant, or another git branch.

## [0.10.0] - 2026-12-29

### Added

- Sign in with the Google or Microsoft account that your company gives you: choose “Sign in with my work account” under the code, when agenteca.org offers it. The code is then entered on agenteca.org, and “Sign in again” goes back to the same account.

## [0.9.0] - 2026-12-28

### Added

- The site that a company has for itself: “Sign in”, at the top of the Agenteca tool window, then its address and the code on its page. No terminal is needed.
- The account page says when a sign-in has ended, and “Sign in again” goes back to the same site.
- The certificates that your computer trusts are accepted, such as those that a company signs itself. When a server cannot be reached, the message gives the reason.

## [0.8.0] - 2026-12-28

### Added

- The private space of your company: “Sign in”, at the top of the Agenteca tool window, shows a code to enter on GitHub. The packages that the space shows you then appear first in the list, and install like the others.
- When a private space limits what you can install from the public catalog, the tool window shows only what the space has accepted, and says why another package cannot be installed.

### Fixed

- The full text of a plan gives the name of a removed package, not only its address.
- A click made just as a page was being refreshed is no longer lost.

## [0.7.1] - 2026-12-27

### Added

- The private catalogs of a server you added to `ahub`: once signed in to it (`ahub login --registry <name>`, in a terminal), its extensions appear with those of the public catalog (`ahub` 0.10.2).

### Fixed

- Two packages with a skill, a command or an agent of the same name install together: the second one gets another name (`setup` becomes `kit-setup`), said before you install. Until now, `ahub` refused them, so that some packs could not be installed with everything they offer.
- Extensions kept in a private repository install with the sign-ins that git has already saved on the computer. When there is none, the message says what to do.
- Repositories in a GitLab subgroup, in Azure DevOps or on a Bitbucket server of a company were not found.
- The page of an installed extension that came from a private repository opens, and the catalog shows it as installed.

## [0.7.0] - 2026-12-26

### Added

- A pack shows what it can do for you, then the software it can connect to ("Which software do you use?"): what matters most is ticked, the rest is offered.

### Changed

- What you take from a pack comes without the online services it would connect by itself: only the software you tick is connected (`ahub` 0.9.0).

## [0.6.7] - 2026-12-26

### Fixed

- Before installing or removing an extension, "It connects your assistant to 5 online services" no longer counts those of the other extensions of the project.
- In a project received from someone else, the programs and online services that are not on this computer yet are listed before installing (`ahub` 0.8.6).

## [0.6.6] - 2026-12-26

### Fixed

- The files that a skill or a command points to outside its own folder are installed with it: the assistant was sent to files that were not there. Fifteen extensions of the catalog had this problem (`ahub` 0.8.5).

## [0.6.5] - 2026-12-26

### Added

- The license of a skill is installed next to it.

### Changed

- Works with `apm` 1.0, the tool of Microsoft that shares the same files: a project where `apm install` had run could no longer be opened (`ahub` 0.8.4).

### Fixed

- An MCP server whose author left the address empty is no longer written in the configuration of the tools, where it could not work.
- A search typed before the list of the catalog has arrived no longer leaves the installed packages under their technical names ("operations" for "Check client identity files (KYC)").

## [0.6.4] - 2026-12-25

### Changed

- The first installation of a package is faster: only the folder it needs is downloaded, not the whole git repository (`ahub` 0.8.3).

### Fixed

- Removing a package also removes the `opencode.json` it had created, even when the installation was run twice.
- A package opened from **Installed** or **Updates** has the same page as from the catalog, in the same tab: its clear name, its description and its link. It was opened in a second tab, under its technical name ("operations" for "Check client identity files (KYC)").
- **Update all**, clicked again while its tab is still open, computes the plan again: it only showed the tab.

## [0.6.3] - 2026-12-24

### Fixed

- Before an installation, an update or a removal, the plan names the tools it is for, not every tool of the project.

## [0.6.2] - 2026-12-24

### Fixed

- With target tools in the settings, updating or removing a package no longer takes it out of the other tools: the setting is used only to install.

## [0.6.1] - 2026-12-24

### Fixed

- **Remove** and **Update** work on the page of a package opened from the catalog: they always ended with "is not a direct dependency".
- Installed packages are recognised by their source, not by their name: a dozen packages of the catalog were never marked as installed, or were in place of another one.

### Changed

- Once an installation is done, the message says what is ready and what to do now, instead of a number of files.
- In a pack, each description takes two lines at most: the whole list can be read at a glance.
- The included `ahub` is 0.8.1.

## [0.6.0] - 2026-12-24

### Added

- **Packs**: a new tab lists the ready-made sets of packages of the catalog (marketing, human resources, legal…). Opening one shows its packages, ticked; untick what you do not want, then install them all with one plan.

### Changed

- Everything about security is said in plain words: what the check noticed, what a package can start, what is added to your project. The exact commands and the list of files are one click away in the plan.
- The included `ahub` is 0.8.0.

## [0.5.0] - 2026-12-23

### Changed

- Packages are shown by what they do (« Create and edit Word documents »), in your language, as on the catalog site; their technical name (`docx`) stays in small print.
- The name of a branch (`main`) is no longer shown as a version in the catalog list.
- The included `ahub` is 0.7.0.

## [0.4.2] - 2026-12-22

### Fixed

- A package with no hook and no MCP server is no longer said to "start no program": its scripts, if it has some, are run by the assistant for a task you give it, and the text now says so.

### Changed

- The included `ahub` is 0.6.0: the search understands a need in plain words, in any language of the catalog, and agents and commands reach the tools that have none (DeepSeek Harness, TRAE, Kimi Code) as skills.

## [0.4.1] - 2026-12-21

### Fixed

- The included `ahub` is 0.5.1: choosing the tools of an installation no longer removes the files of the other tools for the packages already installed; those keep their tools, and the choice is written in `apm.yml`.

### Changed

- The vendor link of the plugin goes to https://agenteca.org.

## [0.4.0] - 2026-12-20

### Added

- Junie, the coding agent of JetBrains, among the tools to install into (with `@agenteca/cli` 0.5.0).
- In the JetBrains plugin, Junie is ticked in advance when no tool is detected in the project.

## [0.3.1] - 2026-12-20

### Changed

- Runs `@agenteca/cli` 0.4.2: the descriptions of the catalog show in the language of the IDE when the catalog has translated them, and `curl … | sh` in the documentation of a package is only a warning.
- The seven new uses of the catalog are named in every language: business, cloud, finance, legal, marketing, mobile apps, web browsing and search.

## [0.3.0] - 2026-12-19

### Added

- Ten more tools to install into: Antigravity, CodeBuddy, DeepSeek Harness (skills only), Gemini CLI, Kimi Code, Mistral Vibe, Qoder, Qwen Code, TRAE and ZCode (with `@agenteca/cli` 0.4.0).

### Changed

- With fifteen tools, the tool filter shows five main tools and a More tools pill that opens the whole list; a tool you chose stays shown. A package that works with every tool says "All 15 tools" instead of fifteen dots. The list of tools to install for is in two columns.

## [0.2.4] - 2026-12-19

### Changed

- New Agenteca icon, the "network of agents" (an A made of linked nodes), for the plugin and its tool window.
- The included `ahub` becomes 0.2.5: the page of a package of the Agenteca catalog opens in well under a second, read from the files the catalog indexed, with no clone.

## [0.2.3] - 2026-12-13

### Fixed

- The included `ahub` becomes 0.2.4: agents taken from a folder of a larger repository show their description.
- Node.js is looked up in the `PATH` without `PathEnvironmentVariableUtil.findInPath`, which IntelliJ 2026.3 schedules for removal (reported by the JetBrains Marketplace verifier on 0.2.2).

## [0.2.2] - 2026-12-13

### Added

- "Explore by use": the uses (tags) of the catalog, with how many packages have each, as on the home page of the site; a click filters the list. Their names are translated.

### Changed

- The included `ahub` (0.2.3) opens a package from a large repository much faster the first time (about 4 seconds instead of more than a minute).

## [0.2.1] - 2026-12-13

### Changed

- `ahub` is included in the plugin and runs with the Node.js of the computer (20 or later), found in the `PATH` of the IDE or in the usual places: nothing to install from npm. Without Node.js, the tool window says so and links to nodejs.org. The command setting is now empty by default; set it to use another `ahub`.
- The included `ahub` (0.2.2) ranks search results by relevance and finds packages by their publisher (`anthropic`, `openai`).

## [0.2.0] - 2026-12-13

### Added

- OpenCode among the target tools (settings, tool filters and pills).

### Changed

- New interface, shared with the VS Code extension and in the "Vitrine" style of the catalog site: catalog with cards and tool filters, one tab per package with its content and security check, plan shown and applied in that tab. Drawn by JCEF; plain lists remain when JCEF is missing.
- The official Agenteca catalog is searched with no setup (with `ahub` 0.2). Its cards show the rating, the GitHub stars and the install count of each package.
- After an install, the one-time notice of `ahub` about anonymous install counts appears as a notification, with a button that turns them off.

### Fixed

- Opening the content of a package no longer uses an API deprecated in IntelliJ 2026.3 (reported by the JetBrains Marketplace verifier).

## [0.1.0] - 2026-11-14

### Added

- Agenteca tool window: Installed, Updates, Catalog.
- Installation, update and removal, with the plan shown before agreement.
- Reading the content of a package.
- Settings: path of `ahub`, target tools.
- Interface in English, French, Spanish, Chinese and Hindi, following the language of the IDE.
