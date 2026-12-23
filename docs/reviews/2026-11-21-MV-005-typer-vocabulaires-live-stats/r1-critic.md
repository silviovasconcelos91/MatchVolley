---
type: critic-review
round: 1
bloquants: 0
majeurs: 2
mineurs: 6
---
# Revue critique — MV-005 : typer les vocabulaires fermés du payload live stats, 400 enveloppé sur JSON invalide

Périmètre : `git diff 74f3cbb` et les fichiers non suivis de la branche `feat/MV-005-typer-vocabulaires-live-stats`, plus la note `00-implementation.md`.

Ce que j'ai vérifié et qui tient :
- **Règle de score** : `ActionCategory.scoredFor` est la seule définition. Le message `scoredFor inconsistent with action category '<c>'` reste identique, car `toString()` vaut `name()`.
- **Validateur** : `action.category() == null` est rejeté (l.117) avant tout appel à `scoredFor`, donc pas de NPE. L'ordre timeout puis malus est cohérent.
- **CA-12** : le filtre `isMyPlayerAction` est bien appliqué aux 3 endroits annoncés. L'IT est discriminant : avant le correctif, le joueur réel aurait eu `setCount = 2` et le set 2 dans `setStats`.
- **Aucun autre consommateur** de `getWonBy`, `team()` ou `scoredFor()` hors des services listés, et aucune requête JPQL ou SQL sur `won_by`.
- **Provenance des golden files (CA-1)** : les fichiers `src/test/resources/live-stats/*` datent de 10:37-10:38, avant `Side.java` (10:39:48), le validateur (10:40) et `JacksonConfig` (10:42). C'est cohérent avec la note.
- **`LiveVocabularyAuditIT`** compare des écarts avant/après et nettoie ses lignes : il ne dépend pas de l'ordre des IT, alors que l'IT CA-12 insère aussi un temps mort avec joueur.
- **Handler 413** : la redirection par la cause est couverte par le test MV-004 existant.

Sonde Jackson lancée hors projet (classe jetable dans le scratchpad, classpath Maven + `target/classes`, `FAIL_ON_NUMBERS_FOR_ENUMS` activé comme `JacksonConfig`). Résultats :

| Valeur JSON lue dans `LiveEventDto` | Résultat |
|---|---|
| `"team":" mine"`, `"team":"mine "` | **lu comme `mine`** |
| `"team":"0"`, `"team":""`, `"team":" "` | `InvalidFormatException` |
| `"team":1.5`, `"team":true` | `MismatchedInputException` |
| `"sequence":99999999999`, `"sequence":1e400` | `tools.jackson.core.exc.InputCoercionException` (une `StreamReadException`, pas une `DatabindException`) |
| `"team":1` lu avec un `JsonMapper` par défaut (celui de `LiveStatsSnapshotConverter`) | lu comme `opp` |

---

### CRIT-001 — CA-0 non satisfait : l'audit prod n'est pas fait, donc le choix entre lecture stricte et tolérante n'est pas tranché [MAJEUR]
- **Localisation** : `docs/tickets/MV-005-typer-vocabulaires-live-stats.md` (CA-0) ; `src/test/resources/audit/MV-005-ca0-audit.sql`
- **Constat** : CA-0 fait partie de la définition de « fini ». Les requêtes sont écrites et testées, mais aucun résultat n'est consigné dans le ticket. Le code livre la lecture stricte sans savoir si la prod la supporte.
- **Scénario de défaillance** : une ligne `match_live_set_events.events` contient `"category":"Point"` (écrite avant MV-001, jamais validée). Le merge et le déploiement ont lieu sans audit. Le FormatMapper Hibernate lève une exception au chargement de la ligne, et `GET /matches/{id}/live-stats/analysis` ainsi que `GET /players/{id}/season-stats` répondent **500** pour ce match et pour toutes les stats saison du joueur. Attendu (Q2) : lecture tolérante, réponse 200.
- **Preuve** : la note le reconnaît (« Audit CA-0 en attente utilisateur »). `LiveStatsSnapshotConverterTest#should_fail_when_stored_snapshot_has_value_out_of_vocabulary` documente l'échec de lecture stricte côté snapshot.
- **Correction proposée** : l'utilisateur lance A1, A2 et A3 en lecture seule sur Railway et reporte les 3 compteurs dans le ticket. Si A1 ou A3 est supérieur à 0, la lecture tolérante et son IT sont à implémenter avant le merge. Ce n'est pas un défaut de code : c'est un CA ouvert qui bloque le merge.
- **Question au développeur** : aucune. C'est une action utilisateur, à tracer comme condition de merge dans la synthèse (`ARBITRAGE` humain si personne ne la porte).

### CRIT-002 — CA-10 non satisfait : build natif non lancé [MAJEUR]
- **Localisation** : `model/match/Side.java`, `model/match/ActionCategory.java`, `model/match/MatchLiveSetEvent.java:53-55`, `config/JacksonConfig.java`
- **Constat** : CA-10 exige explicitement « Le build natif (`./mvnw -Pnative -DskipTests package`) passe ». La note indique « Build natif non lancé ». Les arguments avancés (pas d'annotation, `VolleyPosition` déjà en natif, `BindingReflectionHintsRegistrar` sur `LiveStatsRequest`) sont plausibles, mais ce sont des arguments, pas une preuve. Le projet a déjà payé ce genre de raisonnement : le commentaire de `LiveStatsSnapshotConverter.java:9-10` rappelle que le FormatMapper JSON d'Hibernate « fails in the native image ».
- **Scénario de défaillance** : `match_live_set_events.events` passe toujours par le FormatMapper Hibernate (`@JdbcTypeCode(SqlTypes.JSON)`), et le classpath contient à la fois Jackson 2 (`com.fasterxml…databind 2.21.2`) et Jackson 3 (`tools.jackson…databind 3.1.2`). Si le mapper retenu par Hibernate en natif n'a pas les métadonnées de réflexion de `Side` ou d'`ActionCategory` (`getEnumConstants`, champs des constantes), la lecture des events échoue. L'analyse et les stats saison répondent alors 500 en prod alors que la JVM est verte. Second risque : un `@Enumerated(STRING)` sur un enum non enregistré pour la réflexion.
- **Preuve** : aucune exécution native. La suite JVM (375 tests) ne couvre pas ce risque.
- **Correction proposée** : lancer `./mvnw -Pnative -DskipTests package`, puis démarrer le binaire contre une base locale et faire un aller-retour POST live-stats, GET analysis, PUT snapshot et GET public. Si quelque chose casse, ajouter un `registerType(Side.class / ActionCategory.class, MemberCategory.values())` dans `NativeConfig`.
- **Question au développeur** : le build est-il lancé ? Si non, qui le lance avant le push sur `master` ? Sans ce résultat, CA-10 n'est pas coché.

### CRIT-003 — Une valeur entourée d'espaces est acceptée et normalisée, contrairement à CA-4 et au contrat publié [MINEUR]
- **Localisation** : `dto/live/LiveEventDto.java`, `LiveSetDto.java`, `LiveActionDto.java` (désérialisation des enums) ; doc `live-stats-api-contract.md` (« Vocabulaires fermés ») et `live-overlay-api-doc.md` (« Format des 400 »)
- **Constat** : l'`EnumDeserializer` de Jackson 3 refait la recherche après `trim()` quand la valeur brute est inconnue. La doc ajoutée affirme pourtant « sensibles à la casse ; toute autre valeur (dont un nombre) → 400 ». Avant le ticket, `TEAMS.contains(" mine")` rejetait cette valeur.
- **Scénario de défaillance** : `POST /matches/x/live-stats` avec `"team":" mine"` ou `"wonBy":"opp "`. Résultat obtenu : 201, valeur stockée `mine`. Attendu selon CA-4 et la doc : 400 `Invalid value ' mine' at …`. Pas de corruption, puisque la valeur est normalisée. En revanche la doc ment, et l'audit A1 compte `' mine'` comme hors vocabulaire alors que la lecture stricte l'accepte. A1 peut donc surestimer et pousser à implémenter une lecture tolérante inutile.
- **Preuve** : sonde ci-dessus (`" mine" -> OK mine`, `"mine " -> OK mine`).
- **Correction proposée** : le plus simple est de documenter (« espaces de début et de fin ignorés ») et de l'accepter. Sinon, ajouter un test IT qui fige le comportement choisi. Je ne demande pas d'annotation (Q4).
- **Question au développeur** : acceptes-tu de documenter ce comportement et de le figer par un test, ou veux-tu le rejeter ?

### CRIT-004 — Les 400 de désérialisation ne laissent plus aucune trace côté serveur [MINEUR]
- **Localisation** : `config/GlobalExceptionHandler.java:85-92`
- **Constat** : avant MV-005, `HttpMessageNotReadableException` était résolue par `DefaultHandlerExceptionResolver`, qui journalise en WARN (`Resolved [… JSON parse error: …]`) avec le message Jackson complet : type, chemin, valeur. Le nouvel `@ExceptionHandler` intercepte l'exception plus tôt et ne journalise rien.
- **Scénario de défaillance** : une version du front envoie `"category":"Neutral"` au « Envoyer et terminer ». Le coach reçoit une erreur générique, car `unwrap` ignore le `message`, et perd sa saisie (risque nommé dans le ticket). Côté serveur, aucune ligne de log ne permet de savoir quel champ a été refusé. Aujourd'hui, le WARN Spring le permettrait.
- **Preuve** : aucun `log` ni `@Slf4j` dans `GlobalExceptionHandler`. `DefaultHandlerExceptionResolver` définit sa propre catégorie de log WARN, ce qui explique la trace d'avant.
- **Correction proposée** : `log.warn("Unreadable request body: {}", ex.getMessage())` dans `handleNotReadable`. Le message interne reste dans les logs et n'est jamais renvoyé au client.
- **Question au développeur** : la perte de cette trace était-elle voulue ?

### CRIT-005 — Un nombre hors bornes produit « Malformed JSON request body » sans chemin [MINEUR]
- **Localisation** : `config/JsonErrorMessages.java:48-52`
- **Constat** : `of()` ne cherche qu'une `DatabindException`. Le débordement d'un entier lève une `InputCoercionException`, qui hérite de `StreamReadException` et n'est jamais enveloppée avec un chemin.
- **Scénario de défaillance** : `"sequence": 99999999999` ou `"setNumber": 1e400`. Message obtenu : `Malformed JSON request body`. Attendu, cohérent avec CA-4 et CA-6 (« champ de type incorrect ») : `Invalid value '99999999999' at sets[0].events[0].sequence`. Le JSON est syntaxiquement valide, donc le message est faux. Il reste enveloppé, sans interne Java : CA-6 est respecté à la lettre.
- **Preuve** : sonde ci-dessus (`seq 99999999999 -> tools.jackson.core.exc.InputCoercionException`).
- **Correction proposée** : dans `of()`, traiter `StreamReadException` / `InputCoercionException` en essayant le chemin du parseur (`getProcessor()` puis `streamReadContext().pathAsPointer()`, ou équivalent). À défaut, utiliser un message neutre « Invalid JSON value » plutôt que « Malformed ». Ajouter un cas à `JsonErrorMessagesTest`.
- **Question au développeur** : préfères-tu corriger ou documenter la limite ?

### CRIT-006 — La note affirme qu'une `category` null en base « se lit sans erreur », mais l'analyse plante dessus [MINEUR]
- **Localisation** : `service/LiveStatsAnalysisService.java:101,110-115` ; note § « Audit CA-0 » (« Une valeur null ou absente ne compte pas : elle se lit sans erreur »)
- **Constat** : `categoryByKey.putIfAbsent(key, null)` enregistre la clé avec une valeur null. `getOrDefault(key, neutral)` renvoie alors `null`, puisque la clé existe, et `switch (category)` lève une NPE. Le défaut existait déjà avec le `switch` sur `String`, donc ce n'est pas une régression. Mais l'audit, conçu pour éviter les 500 sur données legacy, exclut volontairement ce cas en le déclarant inoffensif.
- **Scénario de défaillance** : une ligne legacy contient un event `team: "mine"` avec `action: {"key":"good_recv","category":null}` (c'est le cas planté en séquence 6 de `LiveVocabularyAuditIT`, mais avec `team: null`). `GET …/analysis` répond 500 avant comme après MV-005, et l'audit A1 renvoie 0.
- **Preuve** : sémantique de `HashMap.getOrDefault` (renvoie la valeur, null comprise, si la clé est présente) et `switch` sur enum null, qui lève une NPE.
- **Correction proposée** : au minimum, corriger la phrase de la note et ajouter au script un compteur A4 (`team = 'mine'` et `category` null ou absente). Au mieux, filtrer avec `if (e.action().category() == null) continue;` ou utiliser `Objects.requireNonNullElse(...)` dans `computeActions`. Le correctif est hors périmètre strict, donc à arbitrer.
- **Question au développeur** : ajoutes-tu le compteur A4 pour que l'audit couvre réellement le risque « 500 sur legacy » ?

### CRIT-007 — Trois tests portent un nom qui ne correspond plus à ce qu'ils testent [MINEUR]
- **Localisation** : `LiveStatsPayloadValidatorTest.java:94-98` et `:116-121` ; `LiveSetReplayTest.java:156-164`
- **Constat** :
  - `LiveStatsPayloadValidatorTest#should_reject_when_wonBy_is_unknown` et `#should_reject_when_category_is_unknown` n'appellent plus le validateur. Ils testent un `JsonMapper` local, et non le mapper Spring configuré par `JacksonConfig`. Ils vivent dans la classe de test du validateur alors que le validateur ne rejette plus rien.
  - `LiveSetReplayTest#should_not_count_unknown_scoredFor_as_a_point` teste un `scoredFor` **null**, pas inconnu.
- **Scénario de défaillance** : un développeur réintroduit par erreur `toString()` sur `Side`. Les tests du validateur restent verts parce qu'ils ne passent pas par le validateur, et leur nom fait croire qu'une règle du validateur est couverte. La vraie protection est ailleurs (IT CA-4, `ActionCategoryTest`).
- **Preuve** : lecture des tests cités.
- **Correction proposée** : déplacer les deux cas Jackson dans un test de désérialisation (ou les supprimer, car les IT CA-4 couvrent le cas de bout en bout ; une suppression justifiée n'est pas une désactivation). Renommer le troisième en `should_not_count_point_without_scoredFor_when_replaying`.
- **Question au développeur** : aucune, sauf si tu tiens à ces emplacements.

### CRIT-008 — Le chemin du PUT snapshot (`payload.sets[…]`) s'écarte de l'exemple de CA-4 sans décision tracée dans le ticket [MINEUR]
- **Localisation** : `LiveSessionControllerIT` (cas CA-4 et CA-5) ; ticket CA-4
- **Constat** : CA-4 donne le message `Invalid value 'MINE' at sets[0].events[2].team` pour « POST live-stats **ou** PUT snapshot ». Le PUT renvoie `payload.sets[0]…`. L'interprétation du développeur est la plus juste techniquement (chemin depuis la racine du body), et elle est documentée dans `live-overlay-api-doc.md`. Mais elle n'est pas inscrite dans les Décisions du ticket.
- **Scénario de défaillance** : aucun impact runtime (le front ignore `message`). Le risque porte sur la recette : un relecteur qui vérifie CA-4 à la lettre le déclarera non conforme.
- **Preuve** : `LiveSessionControllerIT` attend `payload.sets[0].events[0].team`.
- **Correction proposée** : ajouter une ligne aux Décisions ou à l'Historique du ticket (« CA-4 : chemin depuis la racine du body ; préfixe `payload.` sur le PUT »), validée par le PO ou l'utilisateur.
- **Question au développeur** : aucune sur le fond. J'accepte l'interprétation sous réserve qu'elle soit tracée.
