---
type: perf-review
round: 1
bloquants: 0
majeurs: 0
mineurs: 1
---
# Revue performance — MV-006, partage d'une équipe entre comptes

Aucun point bloquant ni majeur. Le partage n'ajoute aucune requête par ligne et ne touche pas l'overlay public.

Méthode : lecture du diff depuis `416120f`, des fichiers non suivis, des entités et des migrations. Maven non lancé (consigne) : les comptes de requêtes ci-dessous viennent de la lecture du code, pas de logs SQL. `TeamSharingQueryCountIT` (dans les 443 tests verts) confirme la parité selon le nombre d'auteurs et entre équipes partagées et possédées, avec des équipes sans joueurs.

### PERF-001 — `GET /teams` : le coût par joueur s'applique aussi aux équipes reçues en partage [MINEUR]
- **Localisation** : `service/TeamAccessService.java` (`findTeams`), `model/player/Player.java` (`roles`, `ElementCollection` `EAGER`), `model/team/Team.java` (`players`, `LAZY`)
- **Constat** : la requête de liste est unique, mais le mapping charge ensuite les joueurs de chaque équipe, puis les rôles de chaque joueur. Ce N+1 existait avant. La nouveauté : le nombre d'équipes listées ne dépend plus du seul compte connecté, puisqu'un autre compte peut l'ajouter sans son accord (choix produit Q2).
- **Chiffrage** : environ `1 + T + P` requêtes hors authentification (T équipes, P joueurs distincts). Une équipe partagée de 20 joueurs ajoute 21 requêtes, cinq en ajoutent 105. Cas hostile : 100 équipes de 30 joueurs distincts ajoutées à un même compte (10 ajouts par minute et par IP, soit 10 minutes) donnent environ 3 100 requêtes par `GET /teams`. À l'échelle actuelle (un utilisateur), l'effet est nul.
- **Preuve** : `findAllAccessibleBy` ne fait que `JOIN FETCH t.user` ; `TeamMapper#toDto` parcourt `players`, et chaque `Player` chargé déclenche le `select` de `player_roles`.
- **Correction proposée** : rien d'obligatoire dans ce ticket. Si on veut borner le coût : `@BatchSize(size = 50)` sur `Player.roles` et `Team.players`, deux annotations sans changement de configuration, à vérifier en build natif. Le nombre de requêtes passe alors à l'ordre de `T/50 + P/50`.
- **Question au développeur** : aucune justification demandée. À reprendre quand plusieurs comptes partageront réellement des équipes.

## Points vérifiés, sans constat

### Requêtes (authentification comprise : 2 requêtes, inchangé)
| Chemin | Avant | Propriétaire | Membre |
|---|---|---|---|
| `GET /teams/{id}/matches` | 4 | 4 | 5 |
| Snapshot live, `PATCH`, `:end` | n | n | n + 1 (appartenance) |
| Stats de saison (M matchs) | environ 2M + constante | M + constante | M + constante + 1 |

- `access` : calculé en mémoire à partir de `t.user`, sans requête par équipe.
- `recordedBy` : `LEFT JOIN FETCH` sur les deux requêtes de matchs, sans requête par auteur.
- Stats de saison : le `JOIN FETCH` supprime le chargement du match ligne par ligne. Il reste une requête par match pour les sets (`MatchLiveSession.sets`, `LAZY`), présente avant ce ticket. Elle atteint quelques centaines de requêtes sur une saison complète et concerne maintenant aussi les membres. Hors périmètre, à traiter à part.

### Snapshots live et overlay public
- Overlay `/api/v1/public/live/{code}` : aucun fichier de ce chemin n'est modifié, donc aucun coût ajouté.
- Snapshot : aucune requête ajoutée pour le propriétaire. Une requête `COUNT` sur index unique pour un membre.
- `PATCH` et `:end` prennent désormais `FOR UPDATE` sur la ligne de session : contention limitée à une session, et les lectures publiques (MVCC) ne sont pas bloquées.

### V12 et index
- `uq_team_members_team_user (team_id, user_id)` couvre les recherches d'appartenance et de membres. `idx_team_members_user` couvre la liste des équipes partagées.
- `matches.recorded_by_user_id` sans index : seule une suppression de compte (`ON DELETE SET NULL`) la parcourrait. Je n'ai vu aucune suppression de compte dans le code applicatif, et la table reste petite. Ne pas ajouter d'index.
- `findAllAccessibleBy` (`OR ... IN`) parcourt `teams` en entier. `teams.user_id` n'avait déjà pas d'index, et quelques centaines de lignes coûtent moins de 1 ms.
- `findLiveForUpdate` s'appuie sur `idx_live_sessions_owner`, table purgée à expiration.
- Migration : création d'une table vide et ajout d'une colonne nullable sans valeur par défaut, sans réécriture de `matches`. Les verrous sont brefs au volume actuel.

### Verrous et transactions
- Verrou d'appartenance (`PESSIMISTIC_READ`) et verrou de session : tenus le temps d'une écriture en base. Aucun appel externe sous verrou.
- Le propriétaire ne prend aucun verrou d'appartenance. Un retrait n'attend que les saisies du membre concerné.
- `DELETE /matches/{matchId}` : un `DELETE` par set (quelques unités) sur un chemin rare. Pas besoin de suppression groupée.

### Mémoire
- La règle `add-member` ajoute au plus une clé par IP et par minute au `RateLimiter`, évincée par `evictStaleWindows`.
