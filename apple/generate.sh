#!/usr/bin/env bash
# This fork's project generation: the Apple team ID comes from apple/.team-id, which is not committed.
# Run it after pulling upstream changes or editing project.yml.
set -euo pipefail
cd "$(dirname "$0")"
[[ -s .team-id ]] || { echo "Put your Apple team ID in apple/.team-id" >&2; exit 1; }
PLEZY_TEAM_ID="$(tr -d '[:space:]' < .team-id)"
export PLEZY_TEAM_ID
"$(../tools/install_xcodegen.sh "$HOME/Library/Caches/plezy-tools")" generate
