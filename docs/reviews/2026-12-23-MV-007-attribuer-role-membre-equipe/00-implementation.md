# Implémentation — MV-007 : rôle de chaque membre d'une équipe

## Intention

Le propriétaire donne à chaque membre un rôle : `RECORDER` (consulter et saisir, les droits d'un membre de MV-006) ou `VIEWER` (consulter seulement). Il peut le changer à tout moment. Un passage en `VIEWER` arrête aussitôt la saisie, comme un retrait. Les membres existants gardent leurs droits.

## Choix de conception

- **Deux enums, `TeamRole` (`RECORDER`, `VIEWER`) et `TeamAccess` (`OWNER`, `RECORDER`, `VIEWER`)** — **pourquoi** : `TeamRole` est ce qu'on peut donner et stocker, `TeamAccess` ce qu'un compte voit. `OWNER` est donc refusé dès la lecture du JSON, par le 400 enveloppé existant (`Invalid value 'OWNER' at role`), sans contrôle à écrire. Un seul enum aurait demandé ce contrôle à chaque entrée.
- **Droits par rôle dans `TeamAccessService` seulement** — `TeamMemberService` lui demande si le nouveau rôle permet de saisir (`canRecord(role)`) au lieu de comparer à `VIEWER`. Les `switch` sont exhaustifs, sans `default` : un nouveau rôle ne compile pas tant que ses droits ne sont pas décidés.
- **`findTeamForRecording` : vide pour un tiers, `ForbiddenException` pour un `VIEWER`** — **pourquoi** : les tiers gardent leurs codes historiques (404 au match, 403 à la session), choisis par les appelants ; le 403 du `VIEWER` est le même partout. Le rôle est lu sur la ligne verrouillée.
- **`canAccess` remplacé par `canRecord` pour le pilotage d'une session** — ce contrôle unique couvre snapshot, `PATCH`, `:end` et `liveSessionId`. Un `VIEWER` ne peut donc pas réafficher les noms.
- **Même ordre de verrous que MV-006 (adhésion, puis sessions)** — le changement de rôle prend le verrou exclusif sur l'adhésion par la même méthode que le retrait (`lockMember`), puis appelle le même `revokeSessionsOf`. Deux changements, ou un changement et un retrait, passent l'un après l'autre.
- **Même rôle redonné : aucune écriture** — la comparaison se fait après le verrou, donc avec le rôle validé.
- **V13 sans valeur par défaut durable** — `DEFAULT 'RECORDER'` remplit les lignes existantes puis est retiré. Un ajout sans rôle doit échouer plutôt que donner le droit de saisir. Une contrainte `CHECK` limite aux deux valeurs.
- **`GET /teams` en deux requêtes (équipes possédées, puis adhésions avec leur équipe)** au lieu d'une — **pourquoi** : le rôle arrive avec l'équipe, sans requête par équipe. Alternative écartée : une projection JPQL `new ...`, qui demanderait un hint natif. Effet : les équipes possédées viennent d'abord, puis les partagées, chacune par `id` ; l'ordre n'était pas défini avant.

## Fichiers

- `src/main/resources/db/migration/V13__add_team_member_role.sql` — colonne `role`
- `model/team/TeamRole.java` (nouveau), `TeamAccess.java`, `TeamMember.java` — rôle et accès
- `dto/team/UpdateTeamMemberRequest.java` (nouveau), `AddTeamMemberRequest.java`, `TeamMemberDto.java` — `role`
- `repository/TeamMemberRepository.java` — `findRole` remplace le test d'existence, `findAllByUser`
- `repository/TeamRepository.java` — `findAllByUserOrderById`
- `service/TeamAccessService.java` — droits par rôle
- `service/TeamMemberService.java` — `changeRole`, rôle à l'ajout
- `service/LiveSessionService.java` — pilotage réservé à qui peut saisir
- `controller/TeamController.java` — `PATCH /teams/{id}/members/{userId}`
- `team-sharing-api-doc.md`, `live-overlay-api-doc.md`, `live-stats-api-contract.md` — contrat

## Critères d'acceptation

| CA | Test(s) qui le prouvent |
|----|-------------------------|
| CA-1 | `TeamRoleIT#should_give_requested_role_when_member_is_added`, `#should_make_viewer_when_role_is_absent_or_null` |
| CA-2 | `TeamRoleIT#should_return400_and_change_nothing_when_role_is_unknown` (dont `OWNER`, casse, chaîne vide, nombre, tableau) |
| CA-3 | `TeamRoleIT#should_apply_new_role_at_once_and_keep_joinedAt_when_owner_changes_it`, `#should_have_no_effect_when_same_role_is_given_again`, `#should_refuse_role_change_when_...` (rôle absent) |
| CA-4 | `TeamRoleIT#should_refuse_role_change_when_role_is_missing_or_caller_is_not_owner_or_target_is_not_member` |
| CA-5 | `TeamRoleIT#should_apply_role_to_its_own_team_only_when_member_of_two_teams` (`GET /teams`), `#should_give_requested_role_when_member_is_added` (`GET /teams/{id}`) ; `OWNER` dans les autres réponses : `TeamSharingIT`, `TeamServiceTest`. `MEMBER` n'existe plus dans le code |
| CA-6 | `TeamRoleIT#should_give_requested_role_when_member_is_added`, `#should_apply_new_role_at_once_...` |
| CA-7 | `TeamRoleIT#should_return_same_data_as_owner_when_viewer_reads_team` |
| CA-8 | `TeamRoleIT#should_return403_and_create_nothing_when_viewer_records` |
| CA-9 | `TeamRoleIT#should_return403_when_viewer_manages_team_but_let_them_leave` |
| CA-10 | `TeamSharingIT` et les tests MV-006 de `TeamSharingConcurrencyIT`, dont les membres sont tous `RECORDER` |
| CA-11 | `TeamRoleIT#should_end_sessions_and_refuse_recording_when_recorder_becomes_viewer`, `#should_not_link_match_of_own_team_when_session_belongs_to_a_team_only_viewed` |
| CA-12 | `TeamRoleIT#should_hide_player_names_but_keep_score_on_public_page_when_recorder_becomes_viewer` |
| CA-13 | `TeamRoleIT#should_keep_and_show_recorded_matches_when_recorder_becomes_viewer` |
| CA-14 | `TeamRoleIT#should_save_match_started_before_when_viewer_becomes_recorder_again` |
| CA-15 | `TeamSharingConcurrencyIT`, tests `..._becoming_viewer_while_...` et `..._becomes_viewer_while_...` (les deux ordres) |
| CA-16 | `TeamRoleIT#should_apply_role_to_its_own_team_only_when_member_of_two_teams`, `DataIsolationIT` |
| CA-17 | Documents : `team-sharing-api-doc.md` (rôles, « Droits », § 3), `live-overlay-api-doc.md`, `live-stats-api-contract.md` |

Interprétations :

- **CA-2** : les valeurs sont sensibles à la casse (`viewer` : 400), et une chaîne vide est une valeur inconnue, pas une absence.
- **CA-4** : viser le propriétaire donne 404, car il n'est pas membre.
- **CA-14** : une fois `RECORDER` de nouveau, le créateur peut réafficher les noms de ses sessions terminées, comme après un nouvel ajout dans MV-006.

## Tests

- `TeamRoleIT` (nouveau, 22 cas) : 20 sur 22 rouges avant le code. Les 2 déjà verts ne sont pas détaillés ici ; plusieurs droits d'un `VIEWER` étaient déjà ceux d'un membre.
- `TeamSharingConcurrencyIT` : 11 cas de plus, dont changement contre retrait (deux ordres) et deux changements simultanés. Ils ont été écrits avec le code, pas vus rouges.
- `TeamSharingQueryCountIT` : ajouter deux équipes partagées coûte autant de requêtes que deux équipes possédées (une par équipe, pour l'effectif, comme avant).
- `TeamAccessServiceTest`, `TeamMemberServiceTest` : droits par rôle, sessions arrêtées une seule fois.
- Tests MV-006 : le helper d'ajout demande `RECORDER` ; seules les valeurs attendues de `access` et la présence de `role` changent. Aucun test retiré.
- Résultat `./mvnw test`, après suppression de `target/classes` et `target/test-classes` : `Tests run: 502, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

### Essai de V13

Base jetable, supprimée ensuite. Application démarrée jusqu'à V12, équipe et membre insérés, puis V13 appliquée avec `ddl-auto=validate` :

- démarrage réussi ; le membre existant est `RECORDER`, `joinedAt` inchangé, et crée une session live ;
- ajout sans rôle : `VIEWER` ; `OWNER` : 400 ; passage en `VIEWER` : session `ENDED`, puis 403 à la création ;
- la base refuse un rôle hors liste et un rôle absent.

## Texte proposé pour `CLAUDE.md`

Remplacer la ligne « Exception : une équipe partagée... » par :

> - Exception : une équipe partagée (`team_members`) ouvre à ses membres la lecture de l'équipe, de son effectif, de ses matchs et de leurs stats. La saisie de matchs demande le rôle `RECORDER` ; un `VIEWER` reçoit 403 à toute écriture. Le droit d'un compte authentifié sur une équipe et ses matchs, rôle compris, se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`, `TeamRoleIT`). Une session live n'est pilotée que par son créateur (`LiveSessionService`), tant qu'il a le droit de saisir pour l'équipe. `/players` et le rattachement d'un joueur à une équipe restent réservés au propriétaire.

## Points d'attention

- **Build natif non lancé.** Pas de hint ajouté : les DTOs sont dans des signatures de controller et l'enum dans une entité, comme ceux qui existent déjà. À vérifier en natif : `PATCH` du rôle, `:addMember` avec et sans `role`, `GET /teams` d'un membre (requête JPQL qui renvoie un enum, et `JOIN FETCH` sur l'équipe).
- **Contrat** : `access: "MEMBER"` disparaît et `:addMember` sans `role` donne maintenant `VIEWER`. Le front doit envoyer `role`.
- **Déploiement** : une ancienne version de l'application ne peut plus ajouter de membre une fois V13 appliquée (rôle obligatoire). Sans effet si MV-006 et MV-007 partent ensemble, comme prévu.
