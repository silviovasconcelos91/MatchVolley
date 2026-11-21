---
name: architect-review
description: Lance l'agent architecte de MatchVolley pour challenger un développement au regard de l'architecture du projet (couches controller/service/repository, isolation des données par utilisateur, migrations Flyway, contrat API ApiResponse, native image GraalVM, tests) et produire un rapport docs/architecture/reviews/ lisible par des agents développeurs. À utiliser après un développement, avant un commit ou un merge, quand l'utilisateur demande une revue d'architecture, un avis d'architecte, si un changement « respecte l'archi », « est cohérent avec le projet », ou veut auditer/remettre en question une partie existante du code (package, domaine, fichiers).
argument-hint: "[vide = diff courant] | existant <package|fichiers> | commits <a>..<b> | <description libre>"
context: fork
agent: architect
---

Mission de revue d'architecture.

Argument reçu : `$ARGUMENTS`

## Détermine le périmètre

- **Argument vide** → diff courant : changements non commités (indexés + non indexés + fichiers non suivis pertinents) **et** commits de la branche absents de `master` (`git diff master...HEAD`). Si on est sur `master` sans commit d'avance, seulement le non commité. Si rien du tout ne change, regarde le dernier commit (`HEAD~1..HEAD`) et dis-le dans le rapport.
- **`existant <cible>`** → audit du code existant de la cible (package, domaine comme `live`, ou fichiers). Pas de diff : tout constat va dans « Constats » (la section « Dette existante » reste vide). Concentre-toi sur la cohérence de la cible avec le reste du projet.
- **`commits <a>..<b>`** → `git diff <a>..<b>` et `git log <a>..<b>`.
- **Autre texte** → interprète-le comme une cible ou une intention (« le nouveau endpoint de stats », « LiveSessionService ») et localise le code correspondant ; précise dans `perimetre` ce que tu as retenu.

Dans tous les cas, en plus du périmètre, examine le code voisin qui permet de juger la cohérence (l'équivalent le plus proche dans un autre domaine, les tests associés, la migration liée).

## Exécute

Applique ta méthode et ton référentiel d'architecture, puis écris le rapport dans `docs/architecture/reviews/` au format défini. Le rapport sera repris par des agents développeurs : chaque constat doit pouvoir être corrigé sans relire cette conversation.
