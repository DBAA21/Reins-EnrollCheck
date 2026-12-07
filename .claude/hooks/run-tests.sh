#!/usr/bin/env bash
# Stop hook: when Java or Maven files changed, check that the code still compiles (main and test sources) and send
# Claude back to work if it doesn't. Exit 0 = let Claude stop. Exit 2 = block the stop; stderr is shown to Claude.
#
# It runs in the session's own checkout (its git worktree), never in another session's, so parallel sessions don't
# rebuild each other's target/ folders. It does not run the test suite: locally a session runs the tests for what it
# changed, and CI runs everything on push (CLAUDE.md "Working rules").
set -u

input="$(cat)"

# Don't loop: if this stop was already triggered by the hook, let it through.
if printf '%s' "$input" | grep -Eq '"stop_hook_active"[[:space:]]*:[[:space:]]*true'; then
  exit 0
fi

# The session's working directory, from the hook input; fall back to the project directory.
cwd="$(printf '%s' "$input" | sed -n 's/.*"cwd"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' | head -n 1)"
[ -n "$cwd" ] && [ -d "$cwd" ] || cwd="${CLAUDE_PROJECT_DIR:-$(pwd)}"
root="$(git -C "$cwd" rev-parse --show-toplevel 2>/dev/null)" || exit 0
cd "$root" || exit 0

# No Maven project here: nothing to check.
[ -f pom.xml ] || exit 0

# Only Java sources, resources and POMs matter; docs, the frontend and Claude config don't.
changes="$(git status --porcelain -- '*.java' '*.xml' '*.conf' '*.yml' '*.yaml' '*.properties' '*.sql' \
  ':!docs' ':!frontend' ':!.claude' 2>/dev/null)"
[ -n "$changes" ] || exit 0

log="$(mktemp)"
trap 'rm -f "$log"' EXIT
if mvn -q -Dskip.npm -DskipTests test-compile >"$log" 2>&1; then
  exit 0
fi

{
  echo "The code no longer compiles (mvn -q -Dskip.npm -DskipTests test-compile in $root). Last 60 lines:"
  tail -n 60 "$log"
} >&2
exit 2
