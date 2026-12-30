#!/usr/bin/env sh
set -eu

SCRIPT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(CDPATH= cd -- "$SCRIPT_DIR/.." && pwd)"

chmod +x "$REPO_ROOT/.githooks/pre-push"
git -C "$REPO_ROOT" config core.hooksPath .githooks
echo "Git hooks installed: core.hooksPath = $(git -C "$REPO_ROOT" config --get core.hooksPath)"
echo "Local CI checks will now run automatically before 'git push'."
echo "Emergency bypass: GECKO_SKIP_PRE_PUSH=1 git push  (or git push --no-verify)"
