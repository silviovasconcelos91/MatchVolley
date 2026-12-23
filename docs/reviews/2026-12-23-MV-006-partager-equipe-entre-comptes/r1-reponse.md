# Réponse développeur — round 1

| ID | Position | Résumé |
|----|----------|--------|
| CRIT-001 | CORRIGÉ | Noms masqués au retrait et au départ, sessions déjà terminées comprises |
| CRIT-002 | CORRIGÉ | `DELETE /teams/{id}/members/me`, sans identifiant de compte |
| CRIT-003 | CORRIGÉ | Espaces retirés à l'inscription ; ancien compte trouvé par saisie exacte |
| PERF-001 | REPORTÉ | Dette antérieure, report accepté |
| ARCH-001 | CORRIGÉ | Règle des stats de saison déplacée dans `TeamAccessService` |
| ARCH-002 | CORRIGÉ | `TeamMemberServiceTest` créé, `deleteMatch` couvert |
| ARCH-003 | REPORTÉ | Build natif relancé par le coordinateur sur l'état final |
| ARCH-004 | CORRIGÉ | Javadoc sur les deux requêtes |
| ARCH-D01 | REPORTÉ | Même sujet que PERF-001 |

V12 n'est pas modifiée.

## CRIT-001 — CORRIGÉ
Constat confirmé avant correction : le nom du joueur était encore dans la réponse publique après le retrait.
- **Correctif** : `service/LiveSessionService.java`, `revokeSessionsOf` ; `repository/LiveSessionRepository.java`, `findUnexpiredForUpdate` (sans filtre sur le statut). Les sessions en cours sont terminées, et `showPlayerNames` passe à `false` sur toutes les sessions non expirées du membre pour l'équipe.
- **Réponse à la question** : personne ne pouvait retirer ces noms. Le retrait le fait maintenant lui-même.
- **Test** : `TeamSharingIT#should_hide_player_names_but_keep_score_on_public_page_when_member_is_removed_or_leaves` [retrait, départ]. Il cherche le nom dans tout le corps public, présent avant et absent après, pour une session en cours et une déjà terminée. Il vérifie aussi que le score est identique, que l'ancien ETag reçoit 200 et non 304, que l'expiration d'une session déjà terminée ne bouge pas, et que la session d'une autre équipe garde ses noms. Unitaire : `LiveSessionServiceTest#should_end_running_sessions_and_hide_names_when_member_loses_access`.
- **Limite** : un membre ajouté de nouveau redevient pilote de ses sessions et peut réafficher les noms par `PATCH`, comme avant son retrait. Le titre du match est un texte libre, il n'est pas filtré.

## CRIT-002 — CORRIGÉ
- **Correctif** : `controller/TeamController.java` (`leaveTeam`) et `service/TeamMemberService.java` (`leaveTeam`). 200 pour un membre, 409 pour le propriétaire, 404 pour un tiers.
- **Conflit avec `{userId}`** : aucun. Le segment littéral l'emporte, et `me` n'est pas un UUID. Un autre texte à cette place donne toujours 400.
- **Réponse à la question** : aucun appel ne donnait son `userId` à un compte déjà inscrit. Il n'en a plus besoin.
- **Test** : `TeamSharingIT#should_leave_team_without_account_id_when_member_only_logged_in` (part de `auth:login` seul), `#should_keep_members_when_owner_or_stranger_leaves`. Les tests de CA-16 et CA-18 passent aussi par cette route pour le cas « départ ».
- **Conservé** : un membre qui met son propre `userId` dans `/members/{userId}` reçoit toujours 200.

## CRIT-003 — CORRIGÉ
- **Correctif, inscription** : `service/AuthService.java` (`register`) retire les espaces autour du pseudo. Les retirer plutôt que les refuser n'ajoute aucun 400 au contrat ; la connexion se fait par email, donc rien d'autre ne change. `auth-api-doc.md` le précise.
- **Correctif, anciens comptes** : `service/TeamMemberService.java` (`addMember`) cherche le pseudo sans espaces, puis, s'il n'existe pas, le pseudo tel que saisi.
- **Ordre inverse de celui suggéré, volontairement** : CA-1 dit que les espaces sont ignorés. En cherchant d'abord le texte exact, une espace ajoutée par un clavier donnerait l'accès au compte `"coach "` à la place de `"coach"`, avec une réponse visuellement identique.
- **Réponse à la question** : le front est un projet séparé, je n'ai pas vérifié ce qu'il fait. Le correctif n'en dépend pas pour les nouveaux comptes.
- **Test** : `AuthServiceTest#should_remove_spaces_around_pseudo_when_registering`, `TeamSharingIT#should_add_account_whose_pseudo_has_spaces_when_typed_exactly_and_no_other_matches`, `TeamMemberServiceTest#should_prefer_account_without_spaces_when_both_exist`.
- **Reste** : si `"coach"` et `"coach "` existent tous les deux, le second ne peut pas être ajouté. Le nombre de comptes concernés en production n'a pas été compté.

## PERF-001 et ARCH-D01 — REPORTÉ
Fondé. Le coût par équipe et par joueur de `GET /teams` existait avant, le relecteur le juge nul à l'échelle actuelle. Report accepté par le coordinateur.

## ARCH-001 — CORRIGÉ
- **Correctif** : `service/TeamAccessService.java`, `canReadPlayerStats` ; `PlayerService` l'appelle et garde son 404. `findOwnedTeams` reste en place, comme demandé, et la Javadoc de la classe précise ce qui reste filtré par propriétaire.
- **En plus** : le droit de retirer un membre est passé de `TeamMemberService` à `TeamAccessService#requireCanRemoveMember`, pour la même raison.
- **Critère de validation** : le `grep` proposé (`TeamAccess.OWNER ?`) ne renvoie rien, car l'opérateur est à la ligne suivante. À la lecture, le choix propriétaire ou membre pour les stats n'est plus que dans `TeamAccessService`.
- **Test** : `TeamAccessServiceTest#should_read_stats_of_own_players_when_owner_and_of_team_players_when_member`, `#should_let_owner_remove_anyone_and_member_only_themselves`.

## ARCH-002 — CORRIGÉ
- `TeamMemberServiceTest` couvre les cas demandés, plus le départ et l'ordre verrou, sessions, suppression.
- `LiveStatsServiceTest#should_delete_match_with_or_without_live_stats_when_user_owns_it`, `#should_delete_nothing_when_user_does_not_own_match`.

## ARCH-003 — REPORTÉ
Le build natif du premier état a réussi selon le coordinateur, qui le relancera sur l'état final. Depuis : une route et une requête JPQL modifiée, sans nouvelle entité ni nouveau DTO.

## ARCH-004 — CORRIGÉ
`repository/MatchRepository.java` (`findByIdForUpdate`) et `repository/TeamMemberRepository.java` (`findAllByTeam`). Le `grep` « Does not check who asks » renvoie trois méthodes.

## Questions de l'architecte
- **Q1** : option A, inchangé. Le chargement par `id` suivi du contrôle reste dans `TeamAccessService`.
- **Q2** : tranchée par l'utilisateur, voir CRIT-002.
- **Q3** : voir CRIT-003.
- **Q4** : `CLAUDE.md` complété par le coordinateur, je n'y ai pas touché.

## Conflits entre relecteurs
Aucun. CRIT-002 propose `members/me`, l'architecte `:leave` : l'utilisateur a choisi la première. Pour CRIT-003, l'architecte préférait un ticket séparé ; le correctif tient en quelques lignes et sans migration, il est donc fait ici.

## Résultat `./mvnw test`
Suite complète, après suppression de `target/classes` et `target/test-classes` : `Tests run: 464, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.
