# Implémentation — MV-006 : partager une équipe avec d'autres comptes

## Intention
Le propriétaire d'une équipe l'ouvre à d'autres comptes par leur pseudo. Un membre consulte l'équipe et saisit ses matchs (sessions live comprises) ; le propriétaire garde l'effectif, les membres et la suppression des matchs. Le retrait est immédiat : lectures en 404, session live terminée, enregistrement final refusé. Les autres comptes reçoivent les mêmes codes qu'avant.

## Choix de conception
- **Règle d'accès dans une seule classe, `TeamAccessService`** (équipe, match, session live). **Pourquoi** : c'est le risque n° 1 du ticket. Les services métier n'interrogent plus `teamRepository` avec l'utilisateur courant pour décider d'un accès. Écarté : une condition `OR EXISTS membre` recopiée dans chaque requête de repository. La liste des équipes reste une requête (`TeamRepository#findAllAccessibleBy`), appelée seulement par cette classe.
- **`Optional<Team> findTeamForRecording`, au lieu d'une exception.** **Pourquoi** : les deux appelants gardent leurs codes historiques pour un tiers (CA-22) : 404 à l'enregistrement d'un match, 403 à la création d'une session live.
- **Les lectures de matchs filtrent toujours sur `matches.user_id`, comparé au propriétaire de l'équipe.** **Pourquoi** : `user_id` garde son sens (règle métier du ticket) et l'index `(team_id, user_id)` de V10 sert toujours. Un match ancien dont `team_id` et `user_id` ne concordent pas n'est pas partagé.
- **Auteur du match dans `matches.recorded_by_user_id`, `@ManyToOne` vers le compte, et non une copie du pseudo.** **Pourquoi** : une seule source pour le pseudo. `ON DELETE SET NULL` : le match appartient à l'équipe et survivrait à la suppression du compte de l'auteur.
- **Deux verrous en base pour le retrait simultané (CA-16, CA-18).**
  - *Appartenance* : la saisie par un membre la prend en `PESSIMISTIC_READ`, le retrait en `PESSIMISTIC_WRITE` avant de lire les sessions. Soit la saisie est validée d'abord et le retrait la voit (session terminée, match conservé), soit elle est refusée. Le propriétaire ne prend aucun verrou. Écarté : verrouiller l'équipe, ce qui ferait attendre des membres sans rapport.
  - *Session live* : `:end`, `PATCH` et le rattachement au match chargent la ligne avec `findByIdForUpdate`, comme le snapshot. Hibernate réécrit toutes les colonnes : sans ce verrou, un `PATCH` simultané remettait la session en `LIVE` après le retrait (test à l'appui).
  - Ordre constant quand les deux verrous sont pris : appartenance, puis session. Le snapshot, le `PATCH` et le `:end` verrouillent la session, puis lisent l'appartenance sans la verrouiller : pas d'interblocage.
- **Ajouts simultanés (CA-3) : contrainte unique, `saveAndFlush`, violation traduite en `ConflictException`.** **Pourquoi** : la garantie est dans la base. Écarté : verrouiller l'équipe, ce qui bloquerait aussi les insertions qui la référencent. PostgreSQL et Hibernate journalisent la violation, sans effet pour le client.
- **Au retrait ou au départ, les sessions non expirées du membre pour l'équipe sont terminées et leurs noms masqués** (`LiveSessionService#revokeSessionsOf`, Q6), y compris celles déjà terminées, dont l'expiration ne change pas. **Pourquoi** : la page publique reste en ligne 24 h et plus personne ne peut la modifier. Les sessions expirées sont exclues : les terminer les republierait.
- **Départ par `DELETE /teams/{id}/members/me` (Q7).** Le segment littéral `me` l'emporte sur `{userId}` dans Spring MVC, et `me` n'est pas un UUID : aucune ambiguïté. Même code que le retrait (`endMembership`).
- **Pseudos entourés d'espaces** : retirés à l'inscription, sans nouveau refus. Pour un ancien compte, `:addMember` cherche d'abord le pseudo sans espaces, puis le pseudo tel que saisi. **Pourquoi cet ordre** : CA-1 dit que les espaces sont ignorés ; l'ordre inverse donnerait l'accès au compte `"coach "` sur une simple espace ajoutée par un clavier.
- **Accès du créateur revérifié à chaque appel sur une session (`isDriver`).** Coût : une requête sur index unique par appel, pour un membre seulement ; aucune pour le propriétaire.
- **Suppression par entités (`MatchLiveSession`, puis `Match`), pas par la cascade SQL.** **Pourquoi** : le schéma de test (`create-drop`) n'a pas les `ON DELETE CASCADE` de V6. Le match est verrouillé : la seconde de deux suppressions simultanées reçoit 404 et non 500.
- **`JOIN FETCH` des comptes sur les requêtes de matchs.** **Pourquoi** : les associations to-one sont `EAGER` (règle native) et coûteraient sinon une requête par auteur distinct. Les stats de saison y gagnent aussi la requête qui chargeait chaque match.
- **`team_members.joined_at` en `TIMESTAMPTZ`**, alors que les dates existantes sont en `TIMESTAMP`. **Pourquoi** : c'est le type que Hibernate attend pour un `Instant` et celui du schéma de test.
- **Limite `:addMember` : règle propre dans `RateLimitFilter`, défaut 10 dans le code.** `app.team.add-member-rate-limit-per-minute` permet de la surcharger, sans modifier `application*.properties`. Compteur séparé de celui de l'authentification.

## Fichiers
**Production**
- `src/main/resources/db/migration/V12__add_team_sharing.sql` — table `team_members`, colonne `matches.recorded_by_user_id`.
- `model/team/TeamMember.java`, `model/team/TeamAccess.java` (nouveaux) ; `model/match/Match.java` — `recordedBy`.
- `service/TeamAccessService.java` (nouveau) — règle d'accès ; `service/TeamMemberService.java` (nouveau) — ajout, liste, retrait.
- `service/LiveStatsService.java` — propriétaire et auteur du match, suppression ; `service/LiveSessionService.java` — accès, verrous, fin des sessions au retrait.
- `service/TeamService.java`, `PlayerService.java`, `LiveStatsAnalysisService.java` — passent par `TeamAccessService` ; `AuthService.java` — longueur max du pseudo partagée, espaces autour du pseudo retirés à l'inscription.
- `repository/*` — `TeamMemberRepository` (nouveau), requêtes d'accès, de verrou et `JOIN FETCH` ; méthodes devenues inutiles retirées de `TeamRepository`.
- `controller/TeamController.java`, `LiveStatsController.java` — 5 endpoints ; `config/RateLimitFilter.java` — règle `add-member`.
- `dto/team/{AddTeamMemberRequest,TeamMemberDto,TeamDto}.java`, `dto/match/MatchDto.java`, `mapper/{Team,Match,LiveStats}Mapper.java`.

**Tests**
- Nouveaux : `TeamSharingIT`, `TeamSharingConcurrencyIT`, `TeamSharingQueryCountIT`, `AddMemberRateLimitIT`, `TeamAccessServiceTest`, `TeamMemberServiceTest`, `TeamSharingITSupport`.
- Complétés : `DataIsolationIT`, `AuthServiceTest`, `LiveSessionServiceTest`, `LiveStatsServiceTest`, `PlayerServiceTest`, `MatchMappingTest`, `RateLimitFilterTest`.
- Adaptés aux signatures (mocks, constructeurs), sans assertion retirée : `TeamServiceTest`, `LiveStatsAnalysisServiceTest`, `LiveScoreReplayConsistencyTest`. `BaseIT` relève la limite `:addMember`, comme celle de l'authentification.

**Docs** : `team-sharing-api-doc.md` (nouveau), `live-overlay-api-doc.md`, `live-stats-api-contract.md`, `auth-api-doc.md` (pseudo).

## Critères d'acceptation
Sans préfixe, le test est dans `TeamSharingIT` ; « Conc. » désigne `TeamSharingConcurrencyIT`.

| CA | Test(s) qui le prouvent |
|----|-------------------------|
| CA-1 | `#should_give_access_when_owner_adds_exact_pseudo_with_surrounding_spaces` ; casse : test de CA-2 |
| CA-2 | `#should_reject_and_keep_members_when_pseudo_is_missing_unknown_own_or_already_member` |
| CA-3 | Conc. `#should_return409_when_same_pseudo_is_being_added_by_another_request`, `#should_add_member_once_and_never_return500_when_requests_are_sent_together` |
| CA-4 | `AddMemberRateLimitIT#should_return429_when_ip_exceeds_ten_additions_per_minute` ; défaut de production : `RateLimitFilterTest#should_limit_member_additions_to_ten_per_minute_by_default` |
| CA-5 | `#should_list_own_and_shared_teams_once_with_access_when_member_lists_teams`, `#should_return_access_when_team_is_created_or_its_players_change` |
| CA-6 | `#should_return_same_data_as_owner_when_member_reads_shared_team_and_older_matches` |
| CA-7 | même test que CA-6 ; `#should_return404_when_member_asks_season_stats_of_player_not_in_shared_team` |
| CA-8 | `#should_add_match_to_team_when_member_saves_it` |
| CA-9 | test de CA-8 ; `#should_return_null_recordedBy_when_match_was_saved_before_sharing_existed` |
| CA-10 | `#should_drive_live_session_and_link_it_to_the_match_when_member_records_live` |
| CA-11 | `#should_return403_when_session_is_driven_by_owner_of_team_or_another_member` |
| CA-12 | `#should_delete_match_and_events_when_owner_deletes_it` ; Conc. `#should_return404_when_match_is_being_deleted_by_another_request` |
| CA-13 | `#should_delete_nothing_when_match_is_deleted_by_member_or_stranger` |
| CA-14 | `#should_list_members_without_email_when_owner_asks` |
| CA-15 | `#should_apply_removal_rules_when_owner_or_member_removes_an_access`, `#should_leave_team_without_account_id_when_member_only_logged_in`, `#should_keep_members_when_owner_or_stranger_leaves` |
| CA-16 | `#should_lose_access_but_leave_matches_when_member_is_removed_or_leaves` [retrait, départ] ; Conc. `#should_return404_and_save_nothing_when_member_is_being_removed_while_saving_match`, `#should_keep_match_when_member_is_removed_while_match_is_being_saved` |
| CA-17 | `#should_lose_access_but_leave_matches_when_member_is_removed_or_leaves` |
| CA-18 | `#should_hide_player_names_but_keep_score_on_public_page_when_member_is_removed_or_leaves` [retrait, départ], `#should_end_only_sessions_of_this_team_when_member_is_removed_or_leaves` [retrait, départ], `#should_not_revive_expired_session_when_member_is_removed`, `#should_not_link_match_when_session_belongs_to_a_team_the_member_left` ; Conc. `#should_return403_and_stay_ended_when_member_is_being_removed_while_driving_session` [snapshot, patch, end], `#should_end_new_session_when_member_is_removed_while_session_is_being_created`, `#should_return403_and_create_nothing_when_member_is_being_removed_while_starting_live`, `#should_end_session_and_keep_last_snapshot_when_member_is_removed_while_sending_it` |
| CA-19 | `#should_return403_and_change_nothing_when_member_manages_team` |
| CA-20 | `#should_hide_players_of_owner_when_member_uses_player_endpoints` |
| CA-21 | `#should_return404_when_member_reads_another_team_of_the_owner` |
| CA-22 | `#should_keep_team_hidden_when_account_is_neither_owner_nor_member` ; `DataIsolationIT` (tests existants inchangés, plus `#should_return404_when_using_sharing_endpoints_on_other_users_team`) |
| CA-23 | Documents : `team-sharing-api-doc.md`, section « Équipe partagée » de `live-overlay-api-doc.md` et de `live-stats-api-contract.md` |

Lectures de CA :
- **CA-7** : pour un joueur qui n'est pas dans l'équipe partagée, le membre reçoit 404, même si ce joueur est le sien.
- **CA-16** : « tout nouvel enregistrement de match renvoie 404 » vise l'enregistrement final. La création d'une session live par un ancien membre renvoie 403, comme pour tout tiers (CA-22).
- **CA-18** : si l'ancien membre est ajouté de nouveau, sa session terminée le reste, et ses snapshots reçoivent 409.

## Tests
- `TeamSharingConcurrencyIT` : une opération est gardée ouverte dans une transaction, la requête HTTP concurrente est attendue jusqu'à ce que PostgreSQL la signale bloquée, puis la transaction est validée. L'entrelacement est donc le même à chaque exécution (sauf `requests_are_sent_together`, un envoi réel de 8 requêtes).
- Mutations essayées puis annulées : chacun des trois verrous retiré (session dans `loadOwned`, appartenance partagée, match à supprimer) fait échouer respectivement 2, 4 et 1 tests de cette classe.
- `TeamSharingQueryCountIT` : même nombre de requêtes avec 1 ou 4 auteurs, et pour 3 équipes partagées ou 3 équipes possédées.
- Résultat du premier état `./mvnw test`, après suppression de `target/classes` et `target/test-classes` : `Tests run: 443, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- Résultat après le round 1, même commande : `Tests run: 464, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

### Essai de V12
Base jetable `mv006_v12` créée dans `volleymatch-db-test`, puis supprimée. Application lancée depuis le jar (JVM), Flyway actif : V12 n'a pas changé depuis cet essai.
1. V1 à V11 appliquées, puis insertion d'un compte, d'une équipe et de 3 matchs avec sessions et events.
2. Second démarrage avec `ddl-auto=validate` : V12 appliquée, validation du schéma réussie, application démarrée.
3. Lignes de `matches` identiques avant et après (même empreinte), `recorded_by_user_id` à `NULL` sur les 3.
4. Parcours HTTP sur ce schéma : ajout, session live, match par le membre, `recordedBy`, retrait (session `ENDED`, 404 ensuite), suppression du match.

## Points d'attention
- **`CLAUDE.md`** : complété par le coordinateur avec l'accord de l'utilisateur (Q8), pas par le développeur.
- **Build natif non lancé par le développeur**, à relancer sur l'état final (ARCH-003). À vérifier avant `master` : l'entité `TeamMember` (deux associations `EAGER`), les requêtes avec verrou, la sérialisation de `TeamAccess`, `TeamMemberDto` et `AddTeamMemberRequest`. Aucun hint ajouté : les DTOs sont visibles dans les signatures des controllers, et il n'y a ni projection JPQL ni convertisseur nouveaux.
- **Ancien pseudo entouré d'espaces** : le compte n'est trouvé que si le propriétaire saisit ces espaces, et si aucun compte ne porte le pseudo sans espaces.
- **Suppression d'un match** : la session live terminée qui lui était liée garde son `matchId` jusqu'à sa purge (24 h).
- **Requêtes par équipe déjà présentes** dans `GET /teams` (joueurs de chaque équipe) : non modifiées, hors périmètre.
