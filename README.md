# Agenteca pour les IDE JetBrains

Parcourez un catalogue d'agents IA, lisez ce qu'un paquet contient, installez-le et tenez-le à jour — pour Claude Code, Codex, GitHub Copilot et Cursor — depuis IntelliJ IDEA et les autres IDE JetBrains (2025.3 et suivants).

> État : 0.1.0, non publié sur le JetBrains Marketplace.

## Prérequis

Le plugin est une coque fine au-dessus de la commande `ahub` : il ne contient aucune logique d'installation.

```bash
npm install -g @agenteca/cli
```

Si `ahub` n'est pas trouvé, indiquez son chemin dans **Réglages > Outils > Agenteca**.

## Ce qu'il fait

Une fenêtre d'outils **Agenteca**, à droite, avec trois onglets :

| Onglet | Contenu | Actions |
|---|---|---|
| **Installés** | Paquets du projet | Installer un paquet, voir le contenu, retirer |
| **Mises à jour** | Paquets à mettre à jour | Mettre à jour, tout mettre à jour |
| **Catalogue** | Paquets des registres configurés | Chercher, voir le contenu, installer |

## Rien n'est écrit sans votre accord

1. Le plugin demande le **plan** à `ahub` et l'affiche : fichiers écrits ou retirés, fichiers de configuration modifiés, hooks et serveurs MCP avec leur commande exacte, résultat du scan de sécurité.
2. Vous cliquez sur **Appliquer**, ou vous annulez.
3. `ahub` applique ce plan exact ; si le dépôt a changé entre-temps, il refuse.

- Un paquet dont le scan relève un **problème critique** ne peut pas être installé depuis le plugin.
- Un **fichier modifié à la main** n'est écrasé ou supprimé qu'après un accord distinct, qui liste ces fichiers.
- Le contenu d'un paquet s'ouvre comme **texte brut en lecture seule**.

## Comment il est fait

| Fichier | Rôle |
|---|---|
| `AhubModel.kt` | Lecture du contrat `ahub --json` et texte du plan. Sans dépendance à la plateforme. |
| `AhubCli.kt` | Construction des lignes de commande |
| `AgentecaToolWindowFactory.kt` | Fenêtre d'outils, actions, dialogues ; lance `ahub` avec `GeneralCommandLine` |
| `AgentecaSettings.kt` | Réglages |

Le plugin n'embarque aucune bibliothèque : Kotlin et Gson sont ceux de l'IDE.

## Vérifié, non vérifié

- Vérifié : compilation contre IntelliJ IDEA 2025.3 ; 13 tests unitaires, dont la lecture de **vraies sorties** de `ahub` 0.1.0 (`src/test/resources/fixtures`).
- Vérifié : le vérificateur de plugins de JetBrains (`verifyPlugin`) le déclare compatible avec IntelliJ IDEA 2025.3 (IU-253), sans usage d'API dépréciée, expérimentale ou interne.
- Non vérifié : l'interface elle-même. Le plugin n'a jamais été lancé dans un IDE : la fenêtre d'outils, les dialogues et les réglages n'ont été ni vus ni testés. C'est le premier point à contrôler (`./gradlew runIde`).
- Non vérifié : les IDE autres qu'IntelliJ IDEA, et macOS ou Windows.

## Développement

Il faut un JDK 21 ; s'il manque, Gradle le télécharge.

```bash
./gradlew buildPlugin
```

```bash
./gradlew check
```

```bash
./gradlew runIde
```

`./gradlew verifyPlugin` vérifie contre l'IDE de compilation. Avec `-PverifyRecommended`, contre toutes les versions recommandées par JetBrains : des dizaines de gigaoctets de téléchargement, à réserver à la CI.

Le premier lancement télécharge la plateforme IntelliJ (plusieurs gigaoctets dans le cache de Gradle).

Mettre à jour les sorties de référence après un changement du contrat de la CLI : relancez `ahub … --json` et remplacez les fichiers de `src/test/resources/fixtures`.

## Licence

Apache-2.0.
