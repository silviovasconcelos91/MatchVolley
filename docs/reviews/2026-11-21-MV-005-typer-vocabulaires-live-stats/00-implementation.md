# Implémentation — MV-005 : typer les vocabulaires fermés du payload live stats, 400 enveloppé sur JSON invalide

## Intention
Les valeurs fermées du payload live (`team`, `scoredFor`, `wonBy` : `mine`/`opp` ; `action.category` : `point`/`fault`/`neutral`/`malus`) étaient des `String` recopiées en littéraux dans 5 classes de `service/`. Elles deviennent les enums `Side` et `ActionCategory`. La règle « point → équipe qui agit, faute → adversaire » n'existe plus qu'à un endroit (`ActionCategory.scoredFor`), et les clés d'action interprétées par le backend sont regroupées dans `LiveActionKeys`. Le JSON échangé et stocké ne change pas.
Deux défauts visibles sont corrigés : un JSON illisible renvoie désormais un 400 enveloppé `ApiResponse` (chemin JSON et valeur, sans interne Java), et un temps mort qui porte un joueur est rejeté (400) à l'écriture et ignoré à la lecture des lignes déjà en base.

## Choix de conception
- **Enums `Side { mine, opp }` et `ActionCategory { point, fault, neutral, malus }` dans `model/match/`, à côté de `VolleyPosition`.** **Pourquoi** : décision Q4 (constantes nommées comme le JSON, sans annotation Jackson). C'est le même placement et le même style que `VolleyPosition`, qui sert déjà à la fois au DTO (`LivePlayerDto.poste`) et à une entité (`Player.roles`). `Side` est aussi le type de la colonne `MatchLiveSetEvent.wonBy`. Alternative écartée : `dto/live/`. La raison est que `Side` est aussi le type d'une colonne JPA (`won_by`) et suit `VolleyPosition`. Correction ARCH-D02 : la note disait « une entité dépendrait d'un package DTO », mais `MatchLiveSetEvent` dépend déjà de `dto.live` via le JSONB `events`, cet argument ne tenait donc pas seul.
- **Jackson 3 lit et écrit l'enum par `toString()` (`EnumFeature.READ/WRITE_ENUMS_USING_TO_STRING` à `true` par défaut en Jackson 3), égal à `name()` puisqu'il n'est pas redéfini.** **Pourquoi** : aucune annotation ni hint natif à ajouter. `ActionCategoryTest#should_name_constants_as_json_values_without_annotation_when_declaring_vocabularies` vérifie `name()`, `toString()` et l'absence de toute annotation `*jackson*` sur le type, ses champs et ses méthodes, ce qui protège d'un `toString()` redéfini par erreur.
- **`ActionCategory.scoredFor(Side actor)` renvoie un `Side` nullable, pas un `Optional`.** **Pourquoi** : la valeur reflète le champ JSON `scoredFor`, nullable par contrat. Le seul appelant de production la compare directement (`action.category().scoredFor(event.team()) != event.scoredFor()`, `LiveStatsPayloadValidator.java:137`). La règle CLAUDE.md sur `Optional` vise les retours de repository et de service, pas une méthode d'enum. Un `Optional` forcerait un `.orElse(null)` sans rien gagner. `actor == null` renvoie `null` : le cas ne passe pas le validateur (`team` requis), mais la méthode reste totale.
- **`LiveActionKeys` (classe de constantes `String`) dans `model/match/`, et non un enum.** **Pourquoi** : `action.key` reste ouvert, car le catalogue d'actions appartient au front (hors périmètre). Seules les 11 clés listées par le ticket deviennent des constantes. Ce sont des constantes de compilation, donc utilisables comme `case` dans le `switch` de `PlayerService.toStats`. `ATTACKS` remplace l'ancien `ATTACK_KEYS` privé de l'analyse. La classe est hors de `service/` parce que CA-9 interdit ces littéraux dans `service/`.
- **`VENUES` n'est défini qu'une fois, dans `LiveStatsPayloadValidator` (package-private), et réutilisé par `LiveSessionService`.** **Pourquoi** : CA-9. Le passage de `venue` en enum est hors périmètre. Les deux classes sont dans `service/`, et le validateur est le propriétaire naturel du vocabulaire du payload.
- **Les DTOs de sortie restent en `String` (hypothèse H2).** La conversion passe par `LiveEventRules.nameOf(Side)`, qui renvoie `name()` ou `null`. **Pourquoi** : le ticket exclut le typage des DTOs de sortie. Un seul helper évite de répéter `side == null ? null : side.name()` dans `LivePublicViewService` (5 usages) et `LiveStatsAnalysisService` (2 usages). `PublicActionDto.category` est converti par MapStruct (enum → `String` via `name()`, généré automatiquement). `LiveSetReplay` expose désormais `Side` (`lastScorer()`, `activeTimeout()`) : c'est une API interne au package `service`.
- **`MatchLiveSetEvent.wonBy` passe en `@Enumerated(EnumType.STRING)` sur la colonne `won_by VARCHAR(4)` existante, sans migration.** **Pourquoi** : c'est le pattern déjà en prod pour `LiveSession.status` (`@Enumerated(STRING)` sur `VARCHAR(5)`, `LiveSession.java:68`, V9). La validation `ddl-auto=validate` y est donc déjà éprouvée. `name()` écrit `mine`/`opp`, conformément à `chk_won_by`. CA-2 le vérifie en SQL natif.
- **Handler `HttpMessageNotReadableException` → 400 enveloppé, message construit par `config/JsonErrorMessages`.** Le message est construit à partir du chemin de l'exception Jackson (`JacksonException.getPath()` : propriétés jointes par `.`, indices `[i]`) et de la valeur rejetée (`InvalidFormatException.getValue()`, tronquée à 50 caractères). On obtient `Invalid value 'MINE' at sets[0].events[2].team`, ou `Invalid value at <chemin>` si la valeur n'est pas un scalaire, ou `Malformed JSON request body` (syntaxe, body absent, pas de chemin). **Pourquoi** : décision Q3. Le message de Jackson contient des noms de classes (`vasconcelos...Side`) et n'est jamais recopié. La troncature borne l'écho d'une valeur de 1 Mo. La logique est isolée dans une classe testable sans contexte (`JsonErrorMessagesTest`), et le handler reste une ligne comme les autres.
- **Le handler redirige vers le 413 quand la cause est une `PayloadTooLargeException`.** **Pourquoi** : sans cela, `LiveStatsControllerIT#should_return413_envelope_and_persist_nothing_when_chunked_post_exceeds_one_megabyte` passait à 400 (constaté au premier run). En chunked, `LivePayloadSizeFilter` lève l'exception pendant la lecture Jackson, et Spring l'enveloppe dans `HttpMessageNotReadableException`. Avant MV-005, Spring résolvait le handler 413 par la cause, faute de handler pour l'exception de surface. Le nouveau handler, plus spécifique, prenait la main. Le test MV-004 existant a donc détecté la régression, et elle est corrigée.
- **`JacksonConfig` : `JsonMapperBuilderCustomizer` qui active `EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS`.** **Pourquoi** : par défaut, Jackson lit un nombre JSON comme l'index de la constante (`"team": 0` → `mine`). Avant MV-005, `"team": 0` était lu comme la `String` `"0"` puis rejeté par le validateur. Le passage en enum l'aurait donc silencieusement accepté, en contradiction avec CA-4 (valeur hors vocabulaire → 400). Cette config est en Java, pas dans `application*.properties` (interdit). **Effet global assumé** : `"poste": 0` ou `"roles": [0]` étaient acceptés comme `R4`. Ils sont désormais en 400, ce qui est conforme au contrat (« Valeur hors liste → 400 »). Test : `LiveStatsControllerIT#should_return400_when_posted_team_is_a_number`. Alternative écartée : `@JsonFormat(shape = STRING)` sur les enums, qui contredit Q4 (aucune annotation Jackson).
- **Temps mort avec joueur : rejet dans `validateTimeout` (message `timeout must have player null`), après le contrôle catégorie/`scoredFor`.** **Pourquoi** : même ordre que `validateMalus` (catégorie, puis `player`, puis `trajectory`). Un temps mort qui cumule deux fautes renvoie donc le message de catégorie, comme pour le malus. Les deux chemins d'écriture (POST et PUT snapshot) passent par ce validateur.
- **Lecture des lignes déjà en base (CA-12) : `LiveEventRules.isMyPlayerAction(event)`**, qui exige `team == mine`, `player.id != null`, et ni temps mort ni malus. C'est le seul filtre « action d'un de mes joueurs ». Il est utilisé à 3 endroits : la liste des joueurs et le filtre par joueur de `computePlayerAnalysis`, et `PlayerService.playerEventsOf`. **Pourquoi** : avant, le temps mort était bien exclu des compteurs (`computeScopeStats`), mais le joueur qu'il portait apparaissait dans la liste et se voyait crédité du set (et du match dans les stats saison). Le malus est inclus par cohérence : il est déjà rejeté avec joueur depuis MV-001, et il était déjà exclu des compteurs.
- **Lecture stricte (décision Q2), audit CA-0 en attente.** Aucune tolérance n'est codée : la désérialisation (Hibernate pour `match_live_set_events.events`, `LiveStatsSnapshotConverter` pour `live_sessions.snapshot`) échoue sur une valeur hors vocabulaire. Ce comportement est documenté par `LiveStatsSnapshotConverterTest#should_fail_when_stored_snapshot_has_value_out_of_vocabulary`. Si l'audit trouve des lignes, la lecture tolérante et son IT seront à ajouter avant le merge.
- **Non-régression CA-1 / CA-3 sur fichiers de référence (golden files) capturés avec le code d'avant le ticket.** J'ai écrit `LiveStatsContractRegressionIT` et ses 2 fixtures de requête **avant** toute modification de `src/main`. Une classe de capture temporaire (supprimée ensuite) a enregistré les réponses JSON produites par la base 74f3cbb : GET live-stats, GET analysis, vue publique. Le test passait sur l'ancien code (4/4) avant le refactoring et passe après. La comparaison se fait sur `JsonNode` : l'ordre des clés est ignoré, l'ordre des tableaux non. Deux fixtures : l'exemple complet du contrat, et une variante `timeout-malus` qui couvre temps morts, malus, faute adverse, ace et set à score négatif, absents de l'exemple du contrat. Les champs propres à la session (`code`, `teamName`, `updatedAt`) sont retirés de la vue publique avant la comparaison.
- **CA-9 vérifié par un test qui scanne les sources (`LiveVocabularyLiteralsTest`).** Il lit `src/main/java/.../service/**/*.java` et refuse les littéraux `"mine"`, `"opp"`, `"point"`, `"fault"`, `"neutral"`, `"malus"`, `"timeout"`, `"ace"`, `"attack_*"`, `"block_pt"`, `"serve_fault"`, `"*_recv"`. Il vérifie aussi qu'un seul `VENUES =` existe sous `src/main`. **Pourquoi** : le CA est structurel. Un test empêche la régression alors qu'un grep dans la note ne la verrait pas. Le précédent est `EntityFetchTypeTest`, qui contrôle déjà une règle structurelle. Limite : c'est un scan textuel, et un littéral construit par concaténation lui échapperait.

## Fichiers
**Production**
- `model/match/Side.java` (nouveau) : enum `mine`/`opp`, `opponent()`.
- `model/match/ActionCategory.java` (nouveau) : enum des catégories, `scoredFor(Side)`, seule définition de la règle de score.
- `model/match/LiveActionKeys.java` (nouveau) : les 11 clés interprétées par le backend et `ATTACKS`.
- `config/JsonErrorMessages.java` (nouveau) : message client d'un body illisible (chemin, valeur, sans interne Java) et `findCause`.
- `config/JacksonConfig.java` (nouveau) : `FAIL_ON_NUMBERS_FOR_ENUMS`.
- `config/GlobalExceptionHandler.java` : handler `HttpMessageNotReadableException` (400, ou 413 si la cause est `PayloadTooLargeException`).
- `dto/live/LiveEventDto.java` (`team`, `scoredFor` : `Side`), `LiveActionDto.java` (`category` : `ActionCategory`), `LiveSetDto.java` (`wonBy` : `Side`).
- `model/match/MatchLiveSetEvent.java` : `wonBy` en `Side`, `@Enumerated(STRING)`.
- `service/LiveEventRules.java` : suppression des constantes `MINE`/`OPP`/`TIMEOUT_KEY`/`MALUS_KEY`, ajout de `isMyPlayerAction` et `nameOf`, `malusOf(…, Side)`.
- `service/LiveStatsPayloadValidator.java` : contrôles de vocabulaire retirés (faits par la désérialisation), score via `ActionCategory.scoredFor`, `timeout must have player null`, `VENUES` partagé.
- `service/LiveSetReplay.java`, `LivePublicViewService.java`, `LiveStatsAnalysisService.java`, `PlayerService.java` : enums et `LiveActionKeys` à la place des littéraux, `isMyPlayerAction` pour les stats joueur.
- `service/LiveSessionService.java` : `VENUES` du validateur.

**Tests**
- Nouveaux : `ActionCategoryTest`, `JsonErrorMessagesTest`, `LiveVocabularyLiteralsTest`, `LiveStatsContractRegressionIT`, `LiveVocabularyAuditIT`.
- Ressources : `src/test/resources/live-stats/{contract-example,timeout-malus}-{request,live-stats,analysis,public-view}.json` (requêtes et références capturées avant le ticket), `src/test/resources/audit/MV-005-ca0-audit.sql` (requêtes d'audit CA-0).
- Adaptés (types `String` → enums, aucune assertion retirée) : `LiveSnapshotFixtures` (signatures `Side`), `LiveEventRulesTest`, `LiveSetReplayTest`, `LiveScoreReplayConsistencyTest`, `LivePublicViewServiceTest`, `LiveStatsAnalysisServiceTest`, `LiveStatsPayloadValidatorTest`, `LiveStatsServiceTest`, `LiveStatsSnapshotConverterTest`, `PlayerServiceTest`, `PublicLiveControllerIT`, `LiveSessionControllerIT`, `LiveStatsControllerIT`, `TeamControllerIT`. Les assertions sur les DTOs de sortie gardent les `String` (`"mine"`, `"opp"`, `"fault"`).
- Tests dont le contenu change (CA-11 : une valeur non nulle invalide ne peut plus être construite en Java) :
  - `LiveStatsPayloadValidatorTest#should_reject_when_wonBy_is_unknown` et `#should_reject_when_category_is_unknown` : `"draw"` / `"bonus"` sont maintenant rejetés par la désérialisation (`InvalidFormatException`). Les cas HTTP de bout en bout sont dans les IT (CA-4).
  - `LiveSetReplayTest#should_not_count_unknown_scoredFor_as_a_point` : `"both"` n'est plus représentable. Le test garde l'intention (seul `scoredFor` décide d'un point, pas la catégorie) avec un event `point` sans `scoredFor`.
  - `LiveSessionControllerIT#should_return400_when_poste_is_unknown` : vérifie maintenant le corps (CA-5).
  - Une seule assertion renforcée : `#should_reject_when_scoredFor_inconsistent_with_category` vérifie le message exact (CA-8).

**Docs**
- `live-overlay-api-doc.md` (« Règles de validation ») : le temps mort exige `player` `null`, et une section « Format des `400` » est ajoutée (règle métier, `Invalid value '<v>' at <chemin>`, `Malformed JSON request body`, chemin préfixé par `payload.` sur le PUT snapshot).
- `live-stats-api-contract.md` : ligne `400` du tableau des codes, règle du temps mort (400 avec joueur, ignoré des stats joueur), paragraphe « Vocabulaires fermés » (sensibles à la casse, nombre refusé, `action.key` ouvert).

## Critères d'acceptation
| CA | Test(s) qui le prouvent |
|----|-------------------------|
| CA-0 | **Audit en attente utilisateur** (voir « Audit CA-0 » ci-dessous). Requêtes vérifiées sur des lignes fautives insérées en base de test : `LiveVocabularyAuditIT#should_count_out_of_vocabulary_rows_when_running_audit_queries`. Lecture stricte implémentée (Q2), comportement documenté par `LiveStatsSnapshotConverterTest#should_fail_when_stored_snapshot_has_value_out_of_vocabulary`. Pas d'IT de lecture tolérante : il ne s'écrit que si l'audit trouve des lignes |
| CA-1 | `LiveStatsContractRegressionIT#should_return_same_live_stats_and_analysis_json_as_before_when_contract_payload_is_posted` [contract-example, timeout-malus] (références capturées sur 74f3cbb, vert avant et après le refactoring) |
| CA-2 | `LiveStatsControllerIT#should_store_lowercase_values_in_won_by_and_events_when_payload_is_valid` (SQL natif : `won_by` = `mine`, `opp`, NULL ; `ev->>'team'`, `ev->>'scoredFor'`, `ev->'action'->>'category'` en minuscules) ; `LiveStatsSnapshotConverterTest#should_write_lowercase_vocabulary_when_snapshot_is_stored` |
| CA-3 | `LiveStatsContractRegressionIT#should_return_same_public_view_json_as_before_when_contract_payload_is_sent_as_snapshot` [2 fixtures] ; `LiveStatsSnapshotConverterTest#should_write_lowercase_vocabulary_when_snapshot_is_stored` (snapshot stocké) ; `LivePublicViewServiceTest` (assertions `"mine"`/`"opp"` inchangées) |
| CA-4 | POST : `LiveStatsControllerIT#should_return400_with_path_and_value_and_persist_nothing_when_posted_value_is_out_of_vocabulary` [team `MINE` à `sets[0].events[2].team`, scoredFor `both`, wonBy `draw`, category `bonus`, poste, sequence], `#should_return400_when_posted_team_is_a_number`, `#should_return400_and_persist_nothing_when_posted_team_is_empty`. PUT : `LiveSessionControllerIT#should_return400_with_path_and_keep_nothing_when_snapshot_value_is_out_of_vocabulary` [team, scoredFor], `#should_return400_with_path_when_snapshot_category_or_wonBy_is_out_of_vocabulary`. Chaque cas vérifie enveloppe, message exact et absence d'enregistrement |
| CA-5 | `LiveSessionControllerIT#should_return400_when_poste_is_unknown` (corps : `Invalid value 'Goalkeeper' at payload.sets[0].events[0].player.poste`, `data` null, `status` 400, snapshot non stocké) |
| CA-6 | `LiveStatsControllerIT#should_return400_envelope_when_posted_json_is_malformed` ; cas `sequence`=`abc` du test paramétré CA-4 ; `LiveSessionControllerIT#should_return400_envelope_when_snapshot_revision_has_wrong_type` ; `TeamControllerIT#should_return400_envelope_when_team_body_is_malformed_or_mistyped` (`/teams`, `/players`) ; `JsonErrorMessagesTest` (6 cas). L'assertion commune `assertBadRequestEnvelope` refuse `vasconcelos.`, `java.`, `tools.jackson`, `Exception` |
| CA-7 | `LiveStatsPayloadValidatorTest#should_reject_when_timeout_has_player` (message exact `set 2: event 4: timeout must have player null`) ; POST : `LiveStatsControllerIT#should_return400_and_persist_nothing_when_posted_timeout_has_player` ; PUT : `LiveSessionControllerIT#should_return400_when_snapshot_timeout_has_player` |
| CA-8 | `ActionCategoryTest#should_score_for_expected_side_when_category_scores` (4 lignes du tableau), `#should_score_for_nobody_when_category_does_not_score` (neutral et malus × 2 acteurs), `#should_score_for_nobody_when_actor_is_null` ; message 400 conservé : `LiveStatsPayloadValidatorTest#should_reject_when_scoredFor_inconsistent_with_category` (message exact) |
| CA-9 | `LiveVocabularyLiteralsTest#should_find_no_vocabulary_literal_when_scanning_services`, `#should_define_venues_once_when_scanning_main_sources` |
| CA-10 | `ActionCategoryTest#should_name_constants_as_json_values_without_annotation_when_declaring_vocabularies`. **Build natif non lancé** (voir « Points d'attention ») |
| CA-11 | Suite complète verte, aucun test supprimé ni désactivé (liste des adaptations dans « Fichiers ») |
| CA-12 | IT sur une ligne réellement en base : `LiveStatsControllerIT#should_ignore_player_of_stored_timeout_when_computing_analysis_and_season_stats` (temps mort avec joueur fantôme 999 et avec le vrai joueur, ajouté en SQL ; analyse et `GET /players/{id}/season-stats`). Unitaires : `LiveStatsAnalysisServiceTest#should_ignore_player_of_timeout_when_computing_player_analysis`, `PlayerServiceTest#should_ignore_timeout_carrying_player_when_computing_season_stats` |

Lectures de CA :
- **CA-4, chemin sur le PUT snapshot** : le body du PUT est `{ revision, payload }`, donc le chemin JSON réel commence par `payload.` (`payload.sets[0].events[0].team`). L'exemple du ticket (`sets[0].events[2].team`) correspond au POST, dont le body est le payload lui-même. J'ai gardé le chemin depuis la racine du body, documenté dans `live-overlay-api-doc.md`.
- **CA-6, « n'importe quel endpoint »** : le handler est global, ce qui couvre tout endpoint avec body JSON. Les tests en couvrent 4 (POST live-stats, PUT snapshot, POST teams, POST players).

## Audit CA-0 (en attente utilisateur)
À lancer en lecture seule sur la base de prod (Railway), avant le merge. Les mêmes requêtes sont dans `src/test/resources/audit/MV-005-ca0-audit.sql`, vérifiées par `LiveVocabularyAuditIT`. Merci de reporter les 3 compteurs dans le ticket.

```sql
-- MV-005 / CA-0 : audit des vocabulaires fermés avant passage en enums (lecture stricte).
-- Lecture seule. Chaque requête renvoie une ligne : un compteur.
-- Vérifiée par LiveVocabularyAuditIT (lignes fautives insérées en base de test).
--
-- Règle de lecture reproduite : Jackson (2 et 3) lit une constante d'enum après avoir retiré les caractères <= U+0020
-- en début et fin (String.trim), sensible à la casse. ' mine' est donc lu comme mine et ne compte pas ; 'MINE', 'Point',
-- un nombre ou un booléen comptent. Une valeur null ou absente ne compte pas (lue comme null, sans erreur).

-- A1. Events stockés hors vocabulaire dans match_live_set_events.events (bloquant si > 0) :
--     team ou scoredFor hors 'mine'/'opp', action.category hors 'point'/'fault'/'neutral'/'malus'.
SELECT count(*) AS events_hors_vocabulaire
FROM match_live_set_events e
CROSS JOIN LATERAL jsonb_array_elements(e.events) ev
WHERE (jsonb_typeof(ev -> 'team') <> 'null'
       AND regexp_replace(ev ->> 'team', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
   OR (jsonb_typeof(ev -> 'scoredFor') <> 'null'
       AND regexp_replace(ev ->> 'scoredFor', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
   OR (jsonb_typeof(ev -> 'action' -> 'category') <> 'null'
       AND regexp_replace(ev -> 'action' ->> 'category', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
           NOT IN ('point', 'fault', 'neutral', 'malus'));

-- A2. Temps morts portant un joueur dans match_live_set_events.events (non bloquant, couvert par CA-12).
SELECT count(*) AS temps_morts_avec_joueur
FROM match_live_set_events e
CROSS JOIN LATERAL jsonb_array_elements(e.events) ev
WHERE ev -> 'action' ->> 'key' = 'timeout'
  AND jsonb_typeof(ev -> 'player') = 'object';

-- A3. Snapshots de sessions live hors vocabulaire dans live_sessions.snapshot (bloquant si > 0) :
--     mêmes règles que A1 sur les events, plus sets[].wonBy. Sessions expirées comprises (supprimées sous 1 h).
SELECT count(*) AS snapshots_hors_vocabulaire
FROM live_sessions l
WHERE l.snapshot IS NOT NULL
  AND jsonb_typeof(l.snapshot -> 'sets') = 'array'
  AND EXISTS (
      SELECT 1
      FROM jsonb_array_elements(l.snapshot -> 'sets') st
      WHERE (jsonb_typeof(st -> 'wonBy') <> 'null'
             AND regexp_replace(st ->> 'wonBy', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
         OR (jsonb_typeof(st -> 'events') = 'array' AND EXISTS (
             SELECT 1
             FROM jsonb_array_elements(st -> 'events') ev
             WHERE (jsonb_typeof(ev -> 'team') <> 'null'
                    AND regexp_replace(ev ->> 'team', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
                OR (jsonb_typeof(ev -> 'scoredFor') <> 'null'
                    AND regexp_replace(ev ->> 'scoredFor', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
                        NOT IN ('mine', 'opp'))
                OR (jsonb_typeof(ev -> 'action' -> 'category') <> 'null'
                    AND regexp_replace(ev -> 'action' ->> 'category', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
                        NOT IN ('point', 'fault', 'neutral', 'malus')))));
```

Ce que les requêtes comptent :
- **Valeurs comptées** : casse comprise (`MINE`, `Opp`), et les nombres et booléens. Les espaces en début et fin sont retirés avant comparaison, comme le fait Jackson (CRIT-003) : `' mine'` ne compte pas. Une valeur `null` ou absente ne compte pas : la désérialisation la lit comme `null`. Une `category` ou une `key` `null` provoquait un 500 dans l'analyse et les stats saison (défaut antérieur au ticket) : c'est corrigé par le round 1 (CRIT-006, PERF-002), donc l'audit n'a pas à les compter.
- **`won_by` (colonne)** : non audité, la contrainte `chk_won_by` garantit déjà `mine`/`opp`/NULL.
- **A3 (ajout au périmètre du ticket)** : le ticket ne cite que `match_live_set_events`. Or `live_sessions.snapshot` devient lui aussi strict (Impacts), et une valeur hors vocabulaire y casserait l'overlay public en 500. Les sessions expirent sous 36 h maximum, ce qui rend le risque faible mais non nul.
- **Si A1 ou A3 > 0** : la décision Q2 impose la lecture tolérante, qui n'est pas implémentée ici. Il faudra me renvoyer la tâche avec les lignes en cause (remplacer `count(*)` par `e.id, ev`).

## Tests
- `ActionCategoryTest` (14 cas) : tableau CA-8 complet, acteur null, `Side.opponent()`, nommage des constantes et absence d'annotation Jackson.
- `JsonErrorMessagesTest` (6) : chemin et valeur (enum, mauvais type scalaire), chemin seul (objet à la place d'une chaîne), troncature à 50 caractères, JSON malformé, body absent.
- `LiveVocabularyLiteralsTest` (2) : aucun littéral de vocabulaire dans `service/`, `VENUES` défini une seule fois.
- `LiveStatsContractRegressionIT` (4) : non-régression JSON (POST + GET, analyse, vue publique) sur 2 fixtures.
- `LiveVocabularyAuditIT` (1) : les 3 requêtes d'audit comptent exactement les lignes fautives insérées (4 events dont un qui cumule deux fautes, 1 temps mort avec joueur, 2 snapshots), et ignorent les valeurs null ou absentes et un temps mort avec `player: null`.
- `LiveStatsControllerIT` (+12 cas) : CA-2, CA-4 (6 valeurs paramétrées, nombre, chaîne vide), CA-6 malformé, CA-7, CA-12 de bout en bout.
- `LiveSessionControllerIT` (+5 cas, 1 renforcé) : CA-4 et CA-5 sur le PUT, CA-6 `revision` mal typé, CA-7.
- `TeamControllerIT` (+1) : CA-6 hors live.
- `LiveStatsAnalysisServiceTest` (+1), `PlayerServiceTest` (+1), `LiveStatsPayloadValidatorTest` (+1), `LiveStatsSnapshotConverterTest` (+2).
- Cycle TDD :
  - `LiveStatsContractRegressionIT` a été écrit et vu vert sur le code d'avant (4/4).
  - Les nouveaux tests unitaires (`ActionCategoryTest`, `LiveVocabularyLiteralsTest`, timeout avec joueur) ont été écrits avant le code. Ils ne compilaient pas (types absents) ou échouaient (littéraux présents).
  - Le premier run complet après refactoring a révélé la régression 413 chunked, corrigée ensuite (voir « Choix de conception »).
- Vérification complémentaire sur le vrai schéma : `./mvnw test -Dtest='LiveStatsContractRegressionIT,LiveStatsControllerIT#should_store_lowercase_values_in_won_by_and_events_when_payload_is_valid' -Dspring.flyway.enabled=true -Dspring.jpa.hibernate.ddl-auto=validate`.
  - Résultat : Flyway applique V1 à V9 sur la base de test, Hibernate valide le schéma (dont `won_by` en `@Enumerated`) et l'insertion passe la vraie contrainte `chk_won_by` (`Tests run: 5, Failures: 0, Errors: 0`).
  - Les propriétés sont passées en ligne de commande, aucun fichier n'est modifié.
  - Le schéma de la base de test a été remis à vide ensuite (`DROP SCHEMA public CASCADE; CREATE SCHEMA public`) pour le `create-drop` habituel.
- Résultat `./mvnw test` : `[INFO] Tests run: 375, Failures: 0, Errors: 0, Skipped: 0` — `BUILD SUCCESS`.

## Points d'attention
- **Build natif non lancé** (`./mvnw -Pnative -DskipTests package`) : CA-10 n'est pas vérifié en natif. Plusieurs raisons de penser que le risque est faible :
  - pas d'annotation Jackson, et les constantes sont nommées comme le JSON, comme `VolleyPosition`, qui fonctionne déjà en natif comme champ de `LivePlayerDto` ;
  - `Side` et `ActionCategory` sont des types de composants de records déjà couverts par `BindingReflectionHintsRegistrar` sur `LiveStatsRequest` (`NativeConfig.java:30`) ;
  - `JacksonConfig` est un simple bean.

  Le build reste à lancer par l'orchestrateur ou l'utilisateur avant de pousser sur `master`.
- **Audit CA-0 en attente** : le merge est bloqué tant que les compteurs A1 et A3 ne sont pas connus. Si l'un est > 0, la lecture tolérante est à implémenter (Q2).
- **`ddl-auto=validate` sur `won_by`** : vérifié une fois à la main contre le schéma Flyway (voir « Tests »), mais pas en continu, car la CI reste en `create-drop`.
- **Changement global de comportement HTTP** :
  - Tout body illisible, sur tout endpoint, renvoie désormais l'enveloppe `ApiResponse` au lieu du 400 brut de Spring. Le front n'utilise pas `message` (`unwrap`, ticket « Impacts »).
  - Un nombre est refusé pour tout enum (`FAIL_ON_NUMBERS_FOR_ENUMS`), y compris `poste` et `roles`, conformément au contrat. Si un client envoyait un index numérique, il recevra un 400.
- **Valeur rejetée renvoyée au client** : la valeur est tronquée à 50 caractères et renvoyée dans un JSON, jamais dans du HTML. Elle vient de la propre requête de l'appelant.
- **Lecture stricte côté overlay public** : si un snapshot en base contenait une valeur hors vocabulaire, `GET /public/live/{code}` répondrait 500. A3 sert à l'exclure. Les snapshots ont toujours été écrits après validation, mais l'audit le confirme.
- **Fins de ligne** : plusieurs fichiers ont été édités avec `sed` sous Windows. Git signale « LF will be replaced by CRLF », sans impact sur le contenu (le dépôt est en LF).
