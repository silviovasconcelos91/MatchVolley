---
type: perf-review
round: 1
bloquants: 0
majeurs: 0
mineurs: 0
---
# Revue performance — MV-007, rôle de chaque membre d'une équipe

Aucun constat. Les rôles ajoutent une requête fixe à `GET /teams` et aucune au snapshot live. PERF-001 (MV-006) reste reporté et ne s'aggrave pas.

Méthode : lecture de `git diff a6841ef` et des fichiers non suivis. Ni Maven ni Docker (consigne) : les comptes viennent de la lecture du code, pas de logs SQL.

## Requêtes, par rapport à MV-006 (hors authentification, inchangée)

| Chemin | MV-006 | MV-007 |
|---|---|---|
| `GET /teams` | 1 + joueurs et rôles par équipe | 2 + joueurs et rôles par équipe |
| Snapshot, `PATCH`, `:end` — propriétaire | n | n |
| Snapshot, `PATCH`, `:end` — `RECORDER` | n | n (`SELECT m.role` remplace le `COUNT`) |
| Enregistrement de match, création de session | n | n (le rôle est lu sur la ligne déjà verrouillée) |
| Lectures de matchs et stats | n | n |

- `GET /teams` : une requête pour les équipes possédées, une pour les adhésions avec `JOIN FETCH` de l'équipe et de son propriétaire. Le surcoût est de +1, quel que soit le nombre d'équipes. `access` ne coûte aucune requête par équipe, ce que vérifie `should_run_no_query_for_access_of_each_team_when_listing_shared_teams`.
- PERF-001 : même `1 + T + P` à une unité près. Un `VIEWER` ne liste pas plus d'équipes qu'un membre de MV-006.
- Overlay public : aucun fichier de ce chemin n'est modifié.
- `PATCH` du rôle : quelques requêtes sur un chemin rare. Redonner le même rôle n'écrit rien.

## Verrous du changement de rôle
- Même ordre que le retrait (adhésion, puis sessions), par la même méthode `lockMember`. Le snapshot verrouille la session puis lit le rôle sans verrou : je ne vois pas de cycle d'attente.
- `FOR UPDATE` porte sur une seule adhésion. Il n'attend que les écritures en cours de ce membre, soit la durée d'une transaction sans appel externe. Les autres membres ne sont pas bloqués.
- Passage en `VIEWER` : `findUnexpiredForUpdate` s'appuie sur `idx_live_sessions_owner` et ne verrouille que les sessions non expirées de ce membre pour cette équipe. Le passage en `RECORDER` n'en verrouille aucune.

## V13 et index
- `ADD COLUMN ... NOT NULL DEFAULT` avec une valeur constante ne réécrit pas la table sous PostgreSQL 16. La contrainte `CHECK` la parcourt, et `team_members` sera vide ou presque si MV-006 et MV-007 partent ensemble. `DROP DEFAULT` ne touche que le catalogue.
- Aucun index à ajouter sur `role` : la colonne n'est jamais filtrée. `uq_team_members_team_user` et `idx_team_members_user` couvrent les requêtes modifiées.
