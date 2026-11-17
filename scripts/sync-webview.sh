#!/bin/sh
# Copies the web interface shared with the VS Code extension (built there by "npm run build").
# The plugin shows the same catalog, package panel and plan, inside the IDE's own browser (JCEF).
set -e
HERE="$(cd "$(dirname "$0")/.." && pwd)"
VSCODE="${1:-$HERE/../agenteca-vscode}"
cp "$VSCODE/dist/webview.js" "$HERE/src/main/resources/webview/webview.js"
cp "$VSCODE/media/webview.css" "$HERE/src/main/resources/webview/webview.css"
echo "webview copied from $VSCODE"
