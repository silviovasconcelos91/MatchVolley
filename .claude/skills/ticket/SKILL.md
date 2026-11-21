---
name: ticket
description: Transforme une demande d'évolution, de bug ou d'amélioration MatchVolley en ticket structuré et historisé (docs/tickets/MV-xxx), après challenge par l'agent PO (vrai besoin, périmètre minimal, règles métier volley, impacts front/données/overlay, critères d'acceptation testables). À utiliser quand l'utilisateur exprime un besoin, une idée de feature, un bug à corriger ou dit « je veux / j'aimerais que l'app… », « crée un ticket », « challenge ma demande », « spécifie », avant tout développement ; et pour mettre à jour le statut d'un ticket existant.
argument-hint: "<demande en langage naturel> | statut MV-xxx <STATUT> [commentaire]"
---

Tu orchestres le travail de l'agent `po` (Product Owner). Il ne peut pas parler à l'utilisateur : c'est toi qui relaies ses questions et les réponses. Ne réécris pas son analyse, ne réponds pas aux questions à la place de l'utilisateur.

Argument : `$ARGUMENTS`

## Cas 1 — Mise à jour de statut (`statut MV-xxx <STATUT> [commentaire]`)

Édite toi-même `docs/tickets/MV-xxx-*.md` : champ `statut`, champ `maj`, une ligne dans « Historique » (date du jour, statut, commentaire), et la ligne correspondante de `docs/tickets/README.md`. Pas d'agent.

## Cas 2 — Nouvelle demande

1. **Analyse** : lance l'agent `po`, mission « analyser », avec la demande **telle que l'utilisateur l'a écrite** (mot pour mot, plus le contexte utile de la conversation s'il y en a). Garde son identifiant d'agent pour l'étape 3.
2. **Challenge** : présente à l'utilisateur la reformulation du PO et, s'il y en a, son avertissement (demande à déconseiller, doublon). Pose ses questions avec `AskUserQuestion` (options du PO, recommandation en premier). S'il n'a aucune question, passe à l'étape 3 directement.
3. **Finalisation** : renvoie les réponses **au même agent** via `SendMessage` (mission « finaliser ») pour qu'il garde son analyse en contexte. S'il renvoie de nouvelles questions, un seul tour supplémentaire au maximum ; au-delà, demande-lui de finaliser avec des hypothèses explicites.
4. **Restitution** : donne à l'utilisateur le chemin du ticket, son statut, les critères d'acceptation (liste courte) et le hors périmètre.
5. **Enchaînement** : demande avec `AskUserQuestion` : « Lancer le développement de MV-xxx maintenant ? » — options : *Oui, lancer (Recommandé)* / *Modifier le ticket d'abord* / *Plus tard*.
   - Oui → invoque le skill `dev-debate` avec le chemin du ticket. L'utilisateur ne doit jamais avoir à taper la commande lui-même.
   - Modifier → applique ses remarques (via `SendMessage` au même agent `po`), puis repose la question.
   - Plus tard → arrête-toi ; le ticket reste `PRÊT` dans l'index.

Ne démarre jamais le développement sans ce « oui » : la validation du ticket est le point de contrôle humain.
