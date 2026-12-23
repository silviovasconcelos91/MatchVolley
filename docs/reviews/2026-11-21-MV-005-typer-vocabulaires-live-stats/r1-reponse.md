# Réponse développeur — round 1

| ID | Position | Résumé |
|----|----------|--------|
| CRIT-001 | REPORTÉ | Audit prod CA-0 : action humaine, **en attente utilisateur**. Requêtes A1 et A3 durcies (prise en compte du trim, voir CRIT-003) |
| CRIT-002 | REPORTÉ | Build natif CA-10 : **en attente orchestrateur**, qui le lance après ce round |
| CRIT-003 | CORRIGÉ | Jackson retire toujours les espaces en début et fin d'une valeur d'enum (trim non configurable). Comportement accepté, figé par des tests et documenté ; l'audit applique le même trim |
| CRIT-004 | CORRIGÉ | `log.warn` du message Jackson complet dans le handler. Le message n'est jamais renvoyé au client |
| CRIT-005 | CORRIGÉ | Nombre hors capacité du champ : `Invalid value at sets[0].events[1].sequence` (chemin pris dans le contexte du parseur) |
| CRIT-006 | CORRIGÉ | `category` null n'entraîne plus de NPE dans l'analyse (repli sur `neutral`), et `key` null non plus. A4 non ajoutée : le risque de 500 est supprimé dans le code |
| CRIT-007 | CORRIGÉ | Les 2 tests Jackson sont déplacés dans `LiveVocabularyDeserializationTest` (mapper HTTP réel), le test de replay est renommé |
| CRIT-008 | REPORTÉ | Tracer l'interprétation « chemin depuis la racine du body » dans les Décisions du ticket : décision PO ou utilisateur |
| PERF-001 | CONTESTÉ | Comportement antérieur, coût chiffré négligeable par le relecteur lui-même, aucune correction proposée |
| PERF-002 | CORRIGÉ | Le validateur garantit `key` non null à l'écriture, mais pas sur les lignes d'avant MV-001 : garde ajoutée, test à l'appui |
| ARCH-001 | REPORTÉ | = CRIT-002, **en attente orchestrateur** |
| ARCH-002 | REPORTÉ | = CRIT-001, **en attente utilisateur** |
| ARCH-D01 | REPORTÉ | **Confirmé par sonde** : une ligne `events` illisible renvoie **409** avec un nom de classe Java. Ticket séparé recommandé (arbitrage humain) |
| ARCH-D02 | REPORTÉ | Piste pour l'étape 2. La justification inexacte de la note est corrigée |
| Q-A | Position donnée | Option 1 (acter dans CLAUDE.md « entités JPA et vocabulaires du domaine »). Décision humaine, CLAUDE.md non modifié |
| Q-B | Position donnée | Option 1 si l'audit donne 0. Le statut réel est maintenant connu (409, voir ARCH-D01) |

## CRIT-001 — REPORTÉ (en attente utilisateur)
- **Raison** : l'audit doit tourner sur la base Railway en prod, à laquelle je n'ai pas accès. L'orchestrateur confirme que c'est une action humaine.
- **Ce qui a changé** : A1 et A3 comparent désormais les valeurs après retrait des caractères ≤ U+0020 en début et fin, ce que fait Jackson (voir CRIT-003). Sans ce trim, l'audit surestimait : `' mine'` était compté alors que la lecture stricte l'accepte, ce qui pouvait pousser à implémenter pour rien la lecture tolérante. Fichier mis à jour : `src/test/resources/audit/MV-005-ca0-audit.sql`. La copie dans `00-implementation.md` (section « Audit CA-0 ») est aussi mise à jour.
- **Test** : `LiveVocabularyAuditIT#should_count_out_of_vocabulary_rows_when_running_audit_queries`.
  - Ajouts : un event `" mine"` / `"point\t"` / `"mine "` et un snapshot `wonBy: " opp"`, qui ne doivent **pas** être comptés.
  - Compteurs attendus inchangés (4 / 1 / 2) : le trim SQL se comporte comme Jackson.
- **Condition de merge** : A1 et A3 doivent valoir 0. Sinon la lecture tolérante est à implémenter (Q2).

## CRIT-002 — REPORTÉ (en attente orchestrateur)
- **Raison** : l'orchestrateur lance le build natif et le test du binaire après ce round. Je ne l'ai pas lancé.
- **Pistes si ça casse** :
  - `registerType(Side.class, …)` / `registerType(ActionCategory.class, …)` dans `NativeConfig` ;
  - le FormatMapper Hibernate de `events`, sur lequel le critic a raison d'insister (`LiveStatsSnapshotConverter.java:9-10` montre un précédent d'échec).
- **Smoke tests à faire sur le binaire** (repris d'ARCH-001) : POST de `contract-example-request.json` (201), GET analyse (200, JSON identique à `contract-example-analysis.json`), PUT snapshot puis GET public (200), POST avec `"team":"MINE"` (400 `Invalid value 'MINE' at …`).

## CRIT-003 — CORRIGÉ (comportement accepté, documenté, figé)
- **Constat vérifié** :
  - `EnumDeserializer` réessaie la recherche après `text.trim()`, sans option pour le désactiver. C'est le cas dans Jackson 3 (`tools/jackson/databind/deser/jdk/EnumDeserializer.java:228-230` et `:300`, sources 3.1.2) comme dans Jackson 2 (`EnumDeserializer.java:313-315` et `:387`, 2.21.2).
  - Le rejeter demanderait un désérialiseur ou une annotation sur les enums, ce que Q4 exclut.
  - La valeur est normalisée avant stockage, donc aucune donnée n'est corrompue. Le JSON stocké reste canonique.
- **Correctif** :
  - `live-stats-api-contract.md:263` et `live-overlay-api-doc.md:183` : « les espaces en début et fin sont ignorés, `" mine"` est lu `mine` ».
  - `MV-005-ca0-audit.sql` : même règle dans A1 et A3 (`regexp_replace(…, '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')`, qui équivaut à `String.trim()`).
- **Tests** :
  - `LiveVocabularyDeserializationTest#should_read_value_when_surrounded_by_whitespace` : `" mine"`, `"opp "`, `"\tfault"` sont lus et réécrits canoniques.
  - `LiveStatsControllerIT#should_store_canonical_value_when_posted_value_has_surrounding_whitespace` : POST avec `team: " mine"`, `wonBy: "mine "` → 201. Le SQL natif relit `won_by = mine` et `events -> 0 ->> 'team' = mine`.
  - `LiveVocabularyAuditIT` (voir CRIT-001).
- **Écart avec l'ancien comportement** : avant le ticket, `" mine"` était rejeté par le validateur. Le nouveau comportement est plus permissif mais sans effet sur les données. Le front n'envoie jamais d'espaces (valeurs constantes).

## CRIT-004 — CORRIGÉ
- **Correctif** : `config/GlobalExceptionHandler.java:94`, `log.warn("Unreadable request body: {}", ex.getMessage())`, avec `@Slf4j` sur la classe. On retrouve la trace WARN que `DefaultHandlerExceptionResolver` produisait avant. Le cas 413 (`PayloadTooLargeException` en cause) ne journalise pas ce WARN : ce n'est pas un JSON illisible.
- **Test** : `GlobalExceptionHandlerTest` (unitaire, `OutputCaptureExtension`).
  - `#should_log_jackson_message_and_return_clean_message_when_body_is_unreadable` : le log contient `Unreadable request body`, `MINE` et le nom de type Java ; la réponse reste `Invalid value 'MINE' at sets[0].events[0].team`.
  - `#should_return413_without_warning_when_cause_is_payload_too_large`.
- La perte de la trace n'était pas voulue.

## CRIT-005 — CORRIGÉ
- **Correctif** : `config/JsonErrorMessages.java:40` et `:85`. Quand la cause est une `InputCoercionException` (débordement détecté par le parseur, sans chemin databind), le chemin est reconstruit depuis `parser.streamReadContext()` en remontant les contextes tableau et objet jusqu'à la racine. Message produit : `Invalid value at sets[0].events[1].sequence`.
- **Pourquoi sans la valeur** : quand le handler s'exécute, le parseur est déjà fermé et son buffer de texte libéré, si bien que `getString()` ne renvoie plus le token. Je l'ai constaté au premier essai : le test attendant `'99999999999'` a échoué. Extraire la valeur du message Jackson (« Numeric value (…) out of range ») serait fragile. Le format `Invalid value at <chemin>` existe déjà (valeur non scalaire) et figure dans la doc mise à jour (`live-overlay-api-doc.md:183`).
- **Tests** : `JsonErrorMessagesTest#should_name_path_when_number_is_out_of_range` (`99999999999` pour un `Integer`) et `#should_name_path_when_number_overflows_double_range` (`1e400`). La syntaxe invalide reste `Malformed JSON request body` (`#should_return_generic_message_without_internals_when_json_is_malformed`, inchangé et vert).

## CRIT-006 — CORRIGÉ (dans le code, A4 non ajoutée)
- **Constat vérifié** : `putIfAbsent(key, null)` suivi de `getOrDefault` renvoie `null`, et le `switch` lève alors une NPE. Le défaut est antérieur au ticket et la note le décrivait à tort comme sans erreur.
- **Correctif** :
  - `service/LiveStatsAnalysisService.java:102` : une catégorie null n'entre plus dans la map, l'action retombe sur le défaut `neutral` déjà prévu par `getOrDefault`.
  - `:143` : `key` null est gardé avant `ATTACKS.contains`. Le `Set.of(...).contains(null)` lève aussi une NPE, autre défaut antérieur trouvé en corrigeant celui-ci.
  - La phrase de la note (« Valeurs comptées ») est corrigée.
- **Test** : `LiveStatsAnalysisServiceTest#should_count_as_neutral_and_not_fail_when_stored_action_has_no_category_or_key`. Il était rouge (NPE) avant le correctif et passe après.
- **Pourquoi pas A4** : A4 aurait compté des lignes qui provoquaient un 500. Ce 500 n'existe plus, donc un compteur supplémentaire n'aiderait aucune décision et alourdirait l'action demandée à l'utilisateur. A1 et A3 comptent exactement ce que MV-005 rend nouvellement illisible (vocabulaires passés en enum). Les autres champs (`sequence`, `ts`, `poste`) avaient déjà leur type avant le ticket, leur risque n'a donc pas changé.

## CRIT-007 — CORRIGÉ
- **Correctif** :
  - `LiveStatsPayloadValidatorTest#should_reject_when_wonBy_is_unknown` et `#should_reject_when_category_is_unknown` sont **déplacés**, sous le même nom, dans `LiveVocabularyDeserializationTest`. Ce n'est pas une suppression : aucun cas de test n'est perdu.
  - Cette classe construit le mapper avec la vraie config HTTP (`new JacksonConfig().rejectNumbersForEnums().customize(builder)`), et non plus un `JsonMapper` nu.
  - Elle ajoute `#should_reject_when_value_differs_by_case` et `#should_reject_when_enum_value_is_a_number`.
  - `LiveSetReplayTest#should_not_count_unknown_scoredFor_as_a_point` est renommé en `#should_not_count_point_without_scoredFor_when_replaying`.
- **Test** : `LiveVocabularyDeserializationTest` (5 cas).

## CRIT-008 — REPORTÉ (décision PO ou utilisateur)
- **Raison** : le tableau Décisions du ticket porte une colonne « Par » (utilisateur). Je ne peux pas y inscrire une décision que l'utilisateur n'a pas prise.
- **Proposition de ligne** : « CA-4 — chemin JSON depuis la racine du body : `sets[…]` sur le POST, `payload.sets[…]` sur le PUT snapshot ». Déjà documenté dans `live-overlay-api-doc.md` et testé (`LiveSessionControllerIT#should_return400_with_path_and_keep_nothing_when_snapshot_value_is_out_of_vocabulary`).

## PERF-001 — CONTESTÉ
- **Argument** : le recalcul de la vue publique à chaque changement de révision existe depuis bien avant MV-005, que le diff ne modifie pas. Le relecteur le chiffre lui-même (« ~300 events, au plus de l'ordre de la ms, négligeable ») et ne propose aucune correction.
- **Preuve** : `LivePublicViewService#computeState` garde le même nombre de tris (un par set) et de passes. Le golden `*-public-view.json` est identique avant et après.

## PERF-002 — CORRIGÉ
- **Réponse à la question** : oui, à l'écriture. `LiveStatsPayloadValidator.java:117` rejette `action.key == null`, sur les deux chemins d'écriture. Mais les lignes écrites avant MV-001 n'ont jamais été validées (ticket, Risques), et on ne peut donc pas clore le point uniquement par l'argument du validateur.
- **Correctif** : `service/PlayerService.java:102` : un `key` null est compté par catégorie seulement, sans `switch` (donc sans NPE).
- **Test** : `PlayerServiceTest#should_count_category_and_not_fail_when_stored_action_has_no_key`, rouge (NPE) avant le correctif et vert après.

## ARCH-001 / ARCH-002 — REPORTÉ
Voir CRIT-002 (**en attente orchestrateur**) et CRIT-001 (**en attente utilisateur**).

## ARCH-D01 — REPORTÉ (constat confirmé, ticket séparé)
- **Preuve** : sonde IT temporaire (classe supprimée ensuite). Un match valide est posté, puis ses `events` sont remplacés en SQL par `[{"sequence":1,"team":"MINE"}]`, et on appelle `GET …/analysis`. Résultat :
  `409 CONFLICT {"data":null,"message":"Could not deserialize string to java type: java.util.List<vasconcelos.volleymatch.dto.live.LiveEventDto>","status":409}`.
  L'IAE d'Hibernate traverse donc la couche jusqu'au handler `IllegalArgumentException` → 409, avec un nom de classe dans le message.
- **Lien avec MV-005** : le diff l'aggrave **conditionnellement**. Une ligne contenant `"MINE"` était lisible avant (champ String) et sort maintenant en 409. Le défaut lui-même (IAE générique mappée en 409 avec son message) est antérieur et touche toute IAE de librairie.
- **Pourquoi reporté** : la correction (`ConflictException` métier, suppression du handler IAE générique) touche `AuthService`, `RefreshTokenService`, `EmailVerificationService`, `LiveStatsController` et leurs tests, ce qui dépasse le périmètre du ticket. Si l'audit CA-0 donne A1 = A3 = 0, aucune ligne de prod n'atteint ce chemin par le vocabulaire. Je recommande d'en faire un ticket séparé, prioritaire si l'audit trouve des lignes.

## ARCH-D02 — REPORTÉ
- La piste (modèle de stockage distinct des DTOs d'API) relève de l'étape 2.
- La justification inexacte est corrigée dans `00-implementation.md` (§ Choix de conception, 1er point). Le placement repose désormais sur « `Side` est un type de colonne JPA et suit `VolleyPosition` », et non plus sur « une entité dépendrait d'un DTO ».

## Q-A — position
Je recommande l'option 1 : modifier CLAUDE.md en « `model/` → entités JPA et vocabulaires du domaine (enums, constantes de clés) ». Cinq précédents cohérents existent (`VolleyPosition`, `MatchResult`, `LiveSessionStatus`, `Side`, `ActionCategory`), et un package `domain/` créé pour 3 types déplacerait du code sans bénéfice. Décision humaine : CLAUDE.md n'est pas modifié.

## Q-B — position
Option 1 si l'audit donne 0 : les deux chemins d'écriture passent par la désérialisation typée et par le validateur, donc aucune nouvelle ligne fautive ne peut être écrite. Le statut HTTP en cas de ligne illisible est maintenant connu (409 avec nom de classe, voir ARCH-D01). Je ne l'ai pas épinglé dans un test, pour ne pas figer un comportement que tout le monde juge faux. Il sera fixé par le ticket ARCH-D01.

## Conflits entre relecteurs
Aucun conflit réel.
- **CRIT-006 / PERF-002** : les deux demandent la même chose (robustesse sur `category` et `key` null), traitée par un seul correctif.
- **CRIT-006 (ajouter A4) / correctif de code** : les deux solutions sont alternatives. J'ai retenu le correctif de code, qui supprime le risque au lieu de le mesurer.

## Résultat `./mvnw test`
`[INFO] Tests run: 385, Failures: 0, Errors: 0, Skipped: 0` — `BUILD SUCCESS`
