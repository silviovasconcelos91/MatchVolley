---
name: critic-review
description: Lance seul l'agent critic de MatchVolley — relecture impitoyable du diff courant ou d'une cible (bugs, cas limites, nullabilité, transactions, concurrence, tests trompeurs), avec scénario de défaillance pour chaque constat. À utiliser quand l'utilisateur veut « chercher la petite bête », une revue critique, ou savoir ce qui peut casser dans un changement, sans lancer le débat complet (/dev-debate).
argument-hint: "[vide = diff courant] | <fichiers|package> | commits <a>..<b>"
context: fork
agent: critic
---

Mission : revue critique, round 1, sans débat.

Argument : `$ARGUMENTS`

Périmètre : argument vide → changements non commités + commits de la branche absents de `master` (si sur `master` sans avance : non commité seul ; si rien : dernier commit, et dis-le). Sinon la cible indiquée (fichiers, package, `commits a..b`).

Pas de note d'implémentation dans ce mode : déduis l'intention des commits et du code.

Écris ton rapport dans `docs/reviews/<AAAA-MM-JJ>-critic-<slug>.md` (date via `date +%F`).
