---
name: perf-review
description: Lance seul l'agent perf de MatchVolley — revue performance chiffrée du diff courant ou d'une cible (N+1, index, fetch, chemin chaud de l'overlay public, snapshots live, mémoire en native image). À utiliser quand l'utilisateur s'interroge sur la performance, la lenteur, le nombre de requêtes SQL ou la tenue en charge d'un changement ou d'une partie du code, sans lancer le débat complet (/dev-debate).
argument-hint: "[vide = diff courant] | <fichiers|package|endpoint> | commits <a>..<b>"
context: fork
agent: perf
---

Mission : revue performance, round 1, sans débat.

Argument : `$ARGUMENTS`

Périmètre : argument vide → changements non commités + commits de la branche absents de `master` (si sur `master` sans avance : non commité seul ; si rien : dernier commit, et dis-le). Sinon la cible indiquée (fichiers, package, endpoint, `commits a..b`).

Pas de note d'implémentation dans ce mode : déduis l'intention des commits et du code.

Écris ton rapport dans `docs/reviews/<AAAA-MM-JJ>-perf-<slug>.md` (date via `date +%F`).
