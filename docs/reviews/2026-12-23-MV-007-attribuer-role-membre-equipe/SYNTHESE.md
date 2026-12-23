# Synthèse — MV-007 : rôles des membres d'une équipe
- Branche : feat/MV-007-attribuer-role-membre-equipe · base a6841ef (MV-006) · rounds : 1/3
- Tests : `Tests run: 502, Failures: 0, Errors: 0, Skipped: 0` (relancés par l'orchestrateur sur compilation propre)
- Build natif : OK. Rôles essayés de bout en bout sur ce binaire, base migrée de V11 à V13.
- Verdict : **PRÊT** (0 bloquant, 0 majeur)

## Arbitrages requis
Aucun. `CLAUDE.md` précisé avec les rôles, avec l'accord de l'utilisateur.

## Corrigé pendant le débat
| ID | Gravité | Correctif |
|---|---|---|
| CRIT-001 | MINEUR | Deux tests de concurrence enregistrent désormais un match rattaché à une session live (par l'orchestrateur, sans nouvelle relecture) |
| ARCH-001 | MINEUR | Build natif et parcours vérifiés sur l'état final de `src/main` |

## Reportés
PERF-001 (MV-006), non aggravé : une requête fixe de plus sur `GET /teams`, rien par équipe.

## Livraison
- MV-006 et MV-007 partent ensemble (Q3). Une version MV-006 seule ne peut plus ajouter de membre une fois V13 appliquée.
- Pseudos entourés d'espaces en production : 0, vérifié par l'utilisateur le 2026-12-23.
- Le front doit envoyer `role` à l'ajout ; `access: "MEMBER"` n'existe plus.

## Critères d'acceptation
Statut : ✅ pour les 17. Classes de test : voir `00-implementation.md`.

| CA | Couvert par |
|----|-------------|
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

## Non vérifié
V12 et V13 sur la base de production (essayées sur des bases jetables seulement).
