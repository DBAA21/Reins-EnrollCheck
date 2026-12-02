#!/usr/bin/env bash
# Stop hook: run the unit tests when code changed, and send Claude back to work if they fail.
# Exit 0 = let Claude stop. Exit 2 = block the stop; stderr is shown to Claude.
set -u

input="$(cat)"

# Don't loop: if this stop was already triggered by the hook, let it through.
if printf '%s' "$input" | grep -Eq '"stop_hook_active"[[:space:]]*:[[:space:]]*true'; then
  exit 0
fi

cd "${CLAUDE_PROJECT_DIR:-$(git rev-parse --show-toplevel 2>/dev/null || pwd)}" || exit 0

# No Maven project yet: nothing to test.
[ -f pom.xml ] || exit 0

# Only docs, Markdown and Claude config changed: nothing to test.
changes="$(git status --porcelain -- . ':!docs' ':!*.md' ':!.claude' 2>/dev/null)"
[ -n "$changes" ] || exit 0

log="$(mktemp)"
trap 'rm -f "$log"' EXIT
if mvn -q test >"$log" 2>&1; then
  exit 0
fi

{
  echo "mvn -q test failed. Last 60 lines:"
  tail -n 60 "$log"
} >&2
exit 2
