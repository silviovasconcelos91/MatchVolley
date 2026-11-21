#!/usr/bin/env bash
# UserPromptSubmit hook: reminds Claude to route product requests through
# the ticket -> dev-debate pipeline. Claude decides whether the prompt is a
# feature/bug request; this hook only injects the routing rule.
# Skipped for slash commands (the user already chose what to run).

input="$(cat)"

if printf '%s' "$input" | grep -Eq '"prompt"[[:space:]]*:[[:space:]]*"[[:space:]]*/'; then
  exit 0
fi

cat <<'JSON'
{"hookSpecificOutput":{"hookEventName":"UserPromptSubmit","additionalContext":"[Workflow MatchVolley] Si ce message demande une nouvelle fonctionnalite, une evolution de comportement de l'app ou la correction d'un bug produit (meme formule 'je veux...', 'ajoute...', 'ca devrait...', 'il faudrait que...'), n'ecris pas de code : invoque d'abord le skill `ticket` avec la demande mot pour mot. Le skill enchaine ensuite sur `dev-debate` apres validation. Ne s'applique pas : questions, explications, revues, configuration de Claude/outillage (.claude/), reponse a une question deja en cours, demande explicite de faire sans ticket."}}
JSON
exit 0
