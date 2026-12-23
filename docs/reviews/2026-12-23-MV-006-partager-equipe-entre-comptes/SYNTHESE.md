# Synthèse — MV-006 : partager une équipe entre comptes
- Branche : feat/MV-006-partager-equipe-entre-comptes · base 416120f · rounds : 2/3
- Tests : `Tests run: 464, Failures: 0, Errors: 0, Skipped: 0` (relancés par l'orchestrateur sur compilation propre)
- Build natif : OK. Partage essayé de bout en bout sur ce binaire, dans l'image `DockerfileRailway`, base migrée de V11 à V12.
- Verdict : **PRÊT** (0 bloquant, 0 majeur ouvert)

## Arbitrages
Aucun en attente. Tranchés par l'utilisateur pendant le débat : Q6 (noms masqués après un retrait), Q7 (`members/me`), Q8 (`CLAUDE.md`).

## Corrigé pendant le débat
| ID | Gravité | Correctif |
|---|---|---|
| CRIT-001 | MAJEUR | Noms masqués sur toutes les sessions non expirées du membre retiré ou parti |
| CRIT-002 | MAJEUR | `DELETE /teams/{id}/members/me`, sans identifiant de compte |
| CRIT-003 | MINEUR | Espaces autour du pseudo retirés à l'inscription, anciens comptes trouvés par saisie exacte |
| CRIT-101 | MINEUR | Assertion ajoutée sur le masquage après un `PATCH` simultané |
| ARCH-001, 002, 004 | MINEUR | Règle des stats de saison dans `TeamAccessService`, tests unitaires, Javadoc |
| ARCH-003 | MINEUR | Build natif de l'état final réussi |
| ARCH-101 | MINEUR | `CLAUDE.md` et Javadoc précisés : une session live n'est pilotée que par son créateur |

CRIT-101 et ARCH-101 ont été traités par l'orchestrateur après le round 2 (une assertion, du texte), sans nouvelle relecture.

## Reportés
| ID | Raison |
|---|---|
| PERF-001, ARCH-D01 | `GET /teams` charge les joueurs équipe par équipe : dette antérieure, sans effet au volume actuel |

## Avant la livraison
- Compter en production les pseudos entourés d'espaces : `SELECT count(*) FROM app_users WHERE pseudo <> trim(pseudo);` (0 attendu).
- Le partage n'est utilisable qu'avec les écrans du front (`team-sharing-api-doc.md`).

## Critères d'acceptation
Conc. = `TeamSharingConcurrencyIT` ; sans préfixe = `TeamSharingIT` (détail dans `00-implementation.md`). Statut : ✅ pour les 23.

| CA | Couvert par |
|----|-------------|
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

## Non vérifié
- Le comportement sur la base de production (V12 essayée sur des bases jetables seulement).
- Le titre d'un match est un texte libre : un nom de joueur écrit dedans reste public après un retrait.
