#!/usr/bin/env bash
# Review gate for MatchVolley.
#
#   review-gate.sh          Stop hook: if src/main changed since the last review,
#                           block the stop and ask Claude to run /dev-debate --revue.
#   review-gate.sh mark     Record the current src/main state as reviewed
#                           (called by /dev-debate at the end of a debate).
#
# "Reviewed" = fingerprint of (uncommitted diff of src/main + untracked files in
# src/main) stored in .claude/state/reviewed-fingerprint.

set -u

cd "${CLAUDE_PROJECT_DIR:-.}" 2>/dev/null || exit 0
cd "$(git rev-parse --show-toplevel 2>/dev/null)" 2>/dev/null || exit 0

STATE_DIR=".claude/state"
MARKER="$STATE_DIR/reviewed-fingerprint"

fingerprint() {
  {
    git diff HEAD -- src/main
    git ls-files --others --exclude-standard -- src/main | while IFS= read -r f; do
      printf '%s\n' "$f"
      cat -- "$f"
    done
  } | sha1sum | cut -c1-40
}

has_changes() {
  ! git diff --quiet HEAD -- src/main 2>/dev/null \
    || [ -n "$(git ls-files --others --exclude-standard -- src/main)" ]
}

if [ "${1:-}" = "mark" ]; then
  mkdir -p "$STATE_DIR"
  fingerprint > "$MARKER"
  echo "review-gate: src/main marked as reviewed ($(cat "$MARKER"))"
  exit 0
fi

input="$(cat)"

# Second stop in a row after a block: Claude chose not to review (dev unfinished,
# waiting for the user...). Let it stop; the gate fires again on the next stop.
if printf '%s' "$input" | grep -Eq '"stop_hook_active"[[:space:]]*:[[:space:]]*true'; then
  exit 0
fi

has_changes || exit 0

current="$(fingerprint)"
if [ -f "$MARKER" ] && [ "$(cat "$MARKER")" = "$current" ]; then
  exit 0
fi

cat <<'JSON'
{"decision":"block","reason":"Revue automatique : du code sous src/main a change depuis la derniere revue. Si tu consideres ton developpement termine (tests ecrits et ./mvnw test vert), lance maintenant le skill dev-debate en mode revue : /dev-debate --revue <resume en une ligne de ce que tu as developpe>. Si le developpement n'est PAS termine (tu attends une reponse de l'utilisateur, ou tu t'arretes a mi-chemin volontairement), ne lance rien : termine simplement ton tour en le disant, la revue sera redemandee au prochain arret."}
JSON
exit 0
