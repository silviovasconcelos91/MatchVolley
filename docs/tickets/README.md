# Tickets MatchVolley

Historique des évolutions. Chaque ticket est créé via `/ticket <demande>` (challenge par l'agent PO), puis suivi par `/dev-debate` (statuts `EN COURS` → `EN REVUE` → `TERMINÉ`).

Cycle de vie : `BROUILLON` → `PRÊT` → `EN COURS` → `EN REVUE` → `TERMINÉ` (ou `ABANDONNÉ`).

| ID | Titre | Type | Statut | Priorité | Créé | Mis à jour |
|----|-------|------|--------|----------|------|------------|
| [MV-007](MV-007-attribuer-role-membre-equipe.md) | Attribuer un rôle à chaque membre d'une équipe, dont un rôle de consultation seule | feature | EN REVUE | moyenne | 2026-12-23 | 2026-12-23 |
| [MV-006](MV-006-partager-equipe-entre-comptes.md) | Partager une équipe avec d'autres comptes, saisie des matchs comprise | feature | EN REVUE | moyenne | 2026-12-23 | 2026-12-23 |
| [MV-005](MV-005-typer-vocabulaires-live-stats.md) | Typer les vocabulaires fermés du payload live stats et renvoyer un 400 enveloppé sur JSON invalide | dette | EN REVUE | moyenne | 2026-11-21 | 2026-11-21 |
| [MV-004](MV-004-limiter-taille-live-stats.md) | Limiter à 1 Mo la taille du corps de POST live-stats | dette | TERMINÉ | moyenne | 2026-11-20 | 2026-11-21 |
| [MV-003](MV-003-executer-tests-integration.md) | Exécuter les tests d'intégration par défaut et en CI avant le déploiement | technique | TERMINÉ | haute | 2026-11-20 | 2026-11-21 |
| [MV-002](MV-002-rejeu-score-unique.md) | Unifier le rejeu du score d'un set entre l'overlay et l'analyse | dette | TERMINÉ | moyenne | 2026-11-20 | 2026-11-21 |
| [MV-001](MV-001-event-malus-live-stats.md) | Prendre en compte l'event malus dans la validation, l'overlay et l'analyse des stats live | feature | EN REVUE | haute | 2026-11-20 | 2026-11-20 |
