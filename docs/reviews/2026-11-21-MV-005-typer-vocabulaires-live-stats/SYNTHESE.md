# Synthèse — MV-005 Typer les vocabulaires fermés du payload live stats
- Branche : feat/MV-005-typer-vocabulaires-live-stats · base 74f3cbb · rounds : 2/3
- Tests : `[INFO] Tests run: 385, Failures: 0, Errors: 0, Skipped: 0` — BUILD SUCCESS (relancé par l'orchestrateur)
- Build natif : BUILD SUCCESS (GraalVM community 25 en conteneur Linux, comme la CI) + 11/11 smoke tests sur le binaire, profil `prod`, Flyway V1-V9 + `ddl-auto=validate` sur une base vierge
- Verdict : **ARBITRAGE REQUIS** (audit prod CA-0 bloquant le merge, 2 décisions de doc)

## Arbitrages requis
### CRIT-001 / ARCH-002 — Audit SQL prod (CA-0), condition de merge
- Position relecteurs : la lecture stricte est valable seulement si la prod ne contient aucune valeur hors vocabulaire (`r1-critic.md`, `r1-architect.md`, `r2-critic.md`).
- Position développeur : requêtes prêtes et testées (`src/test/resources/audit/MV-005-ca0-audit.sql`, `LiveVocabularyAuditIT`), A1/A3 alignées sur le trim de Jackson (`r1-reponse.md`).
- Options : A1 = A3 = 0 → merge avec lecture stricte ; sinon → lecture tolérante + IT avant merge. Compteurs à reporter dans le ticket.

### CRIT-008 — Préfixe `payload.` du chemin JSON sur le PUT snapshot
- Position relecteur : interprétation acceptée, mais elle doit figurer dans les Décisions du ticket.
- Option : ajouter « CA-4 : chemin depuis la racine du body, préfixe `payload.` sur le PUT snapshot ».

### Q-A — Enums de vocabulaire dans `model/` vs CLAUDE.md (« entités JPA uniquement »)
- Position architecte et développeur : garder le placement (précédent `VolleyPosition`, `MatchResult`, `LiveSessionStatus`) et préciser CLAUDE.md : « `model/` héberge aussi les enums de vocabulaire du domaine ».
- Option alternative : déplacer les enums dans un nouveau package (changement d'architecture, coût sans gain).

## Corrigé pendant le débat
| ID | Gravité | Correctif |
|----|---------|-----------|
| CRIT-003 | MINEUR | Valeur entourée d'espaces acceptée (comportement fixe de Jackson), documentée, testée, prise en compte dans l'audit |
| CRIT-004 | MINEUR | `log.warn` du détail Jackson dans le handler 400 (`GlobalExceptionHandlerTest`) |
| CRIT-005 | MINEUR | Nombre hors bornes → `Invalid value at <chemin>` |
| CRIT-006 / PERF-002 | MINEUR | `category` ou `key` null en base ne fait plus planter analyse ni stats saison (tests rouges avant correctif) |
| CRIT-007 | MINEUR | Tests Jackson déplacés dans `LiveVocabularyDeserializationTest`, test de replay renommé |
| CRIT-002 / ARCH-001 | MAJEUR | Build natif + smoke tests passés par l'orchestrateur (voir ci-dessous) |
| (round 0) | — | Régression 413 → 400 sur corps chunked détectée par un test existant et corrigée par le développeur |

## Contestations acceptées par les relecteurs
| ID | Raison retenue |
|----|----------------|
| PERF-001 | Comportement antérieur, coût de l'ordre de la ms, aucune correction proposée par le relecteur |

## Reportés / mineurs non traités
| ID | Raison |
|----|--------|
| ARCH-D01 | Dette antérieure : toute `IllegalArgumentException` → 409 avec son message ; une ligne `events` illisible renvoie 409 et expose un nom de classe Java (confirmé par sonde du développeur). Ticket séparé recommandé, prioritaire si l'audit trouve des lignes |
| ARCH-D02 | Dette antérieure : JSON stocké = DTO d'API. Piste pour l'étape 2 (hiérarchie scellée) |

## Critères d'acceptation
| CA | Couvert par | Statut |
|----|-------------|--------|
| CA-0 | `LiveVocabularyAuditIT` (requêtes) ; audit prod non lancé | ⚠️ en attente utilisateur |
| CA-1 | `LiveStatsContractRegressionIT` (golden files capturés sur 74f3cbb) + smoke natif | ✅ |
| CA-2 | `LiveStatsControllerIT#should_store_lowercase_values_in_won_by_and_events_when_payload_is_valid` + smoke natif sur vraie contrainte `chk_won_by` | ✅ |
| CA-3 | `LiveStatsContractRegressionIT` (vue publique) + smoke natif | ✅ |
| CA-4 | `LiveStatsControllerIT`, `LiveSessionControllerIT` (paramétrés) + smoke natif | ✅ |
| CA-5 | `LiveSessionControllerIT#should_return400_when_poste_is_unknown` (corps vérifié) + smoke natif | ✅ |
| CA-6 | `LiveStatsControllerIT#should_return400_envelope_when_posted_json_is_malformed`, `TeamControllerIT`, `JsonErrorMessagesTest` | ✅ |
| CA-7 | `LiveStatsPayloadValidatorTest#should_reject_when_timeout_has_player` + IT POST/PUT | ✅ |
| CA-8 | `ActionCategoryTest`, `LiveStatsPayloadValidatorTest#should_reject_when_scoredFor_inconsistent_with_category` | ✅ |
| CA-9 | `LiveVocabularyLiteralsTest` | ✅ |
| CA-10 | `ActionCategoryTest#should_name_constants_as_json_values_without_annotation_when_declaring_vocabularies` + build natif + 11/11 smoke | ✅ |
| CA-11 | Suite complète verte, aucun test supprimé ni désactivé | ✅ |
| CA-12 | `LiveStatsControllerIT#should_ignore_player_of_stored_timeout_when_computing_analysis_and_season_stats` + unitaires | ✅ |

## Vérification native (orchestrateur)
- Build : `ghcr.io/graalvm/native-image-community:25`, `mvnw -Pnative -DskipTests package` → BUILD SUCCESS. Le build Windows local échoue pour une raison d'environnement (Visual Studio absent), sans lien avec le code.
- Binaire lancé en profil `prod` sur une base vierge `native_smoke` (Flyway V1-V9, `ddl-auto=validate`, contrainte `chk_won_by` réelle) :
  - POST live-stats ×2 → 201 ; GET analysis et GET live-stats identiques aux golden files JVM (2 fixtures) ;
  - PUT snapshot → 200 ; overlay public identique au golden file (champs de score) ;
  - POST `team: "MINE"` → 400 `Invalid value 'MINE' at sets[0].events[0].team` ; PUT `poste` invalide → 400 `… at payload.sets[0].events[0].player.poste` ;
  - en base : `won_by` ∈ {`mine`, `opp`}, `team` en minuscules ; 0 log ERROR.
- Base de smoke supprimée ensuite.

## Non vérifié
- Audit prod CA-0.
- Le relecteur architect n'a pas été relancé pour son verdict sur ARCH-001 : la preuve est factuelle (build et smoke ci-dessus).
