---
type: architecture-review
date: 2026-11-21
perimetre: diff courant (git diff 74f3cbb + fichiers non suivis), ticket MV-005
base: feat/MV-005-typer-vocabulaires-live-stats@74f3cbb (modifications non commitées)
verdict: A_CORRIGER
bloquants: 0
majeurs: 2
mineurs: 0
---

# Revue d'architecture — MV-005 typer les vocabulaires fermés du payload live stats

## Synthèse
Le changement remplace les vocabulaires fermés `String` du payload live par les enums `Side` et `ActionCategory`. La règle de score est centralisée dans `ActionCategory.scoredFor`, et les clés d'action interprétées par le backend sont regroupées dans `LiveActionKeys`. Un handler `HttpMessageNotReadableException` renvoie désormais un 400 enveloppé (`JsonErrorMessages`), et un temps mort avec joueur est rejeté à l'écriture et ignoré à la lecture.
La conception s'inscrit bien dans l'architecture :
- les couches sont respectées ;
- le 400 passe par `GlobalExceptionHandler` ;
- aucune migration n'est nécessaire, et le motif `@Enumerated(STRING)` sur `VARCHAR` a déjà un précédent (`LiveSession.status`) ;
- les docs `live-*.md` sont à jour ;
- la non-régression du contrat est prouvée par des golden files capturés avant le refactoring ;
- CA-9 est protégé par un test structurel.

Il reste deux CA non couverts, qui sont des portes de merge : le build natif (CA-10) n'a pas été lancé, et l'audit prod (CA-0) n'a pas été fait. Le placement des enums dans `model/match` est cohérent avec `VolleyPosition`, mais il diverge de la lettre de `CLAUDE.md` (voir Questions ouvertes).

## Constats

### ARCH-001 — CA-10 non couvert : build natif non exécuté [MAJEUR]
- **Catégorie** : native
- **Localisation** : `docs/reviews/2026-11-21-MV-005-typer-vocabulaires-live-stats/00-implementation.md:66` et `:139-144` ; `src/main/java/vasconcelos/volleymatch/config/JacksonConfig.java:16-19` ; `src/main/java/vasconcelos/volleymatch/model/match/MatchLiveSetEvent.java:53-55`
- **Constat** : CA-10 exige que `./mvnw -Pnative -DskipTests package` passe. La note du développeur indique qu'il n'a pas été lancé. Le diff introduit pourtant trois éléments nouveaux sur le chemin natif :
  - un bean `JsonMapperBuilderCustomizer` global ;
  - deux enums désérialisés par deux mappers distincts : le Jackson 3 de Spring MVC et le `JsonMapper` autonome de `LiveStatsSnapshotConverter.java:16`, plus le FormatMapper Hibernate pour `MatchLiveSetEvent.events` (`MatchLiveSetEvent.java:57-59`), alors que `pom.xml:73-82` tire aussi `jackson-databind` 2 ;
  - un `@Enumerated` sur une entité.
- **Règle** : invariant 5 (native image), CLAUDE.md « Si doute, builder en natif localement avant de pousser sur `master` », et le CA-10 lui-même. L'analyse de risque de la note est juste : le précédent est `VolleyPosition` dans `LivePlayerDto`, couvert par `BindingReflectionHintsRegistrar` (`NativeConfig.java:30`), avec `LiveEventDto` atteint via `LiveStatsRequest`. Mais un raisonnement ne remplace pas le critère d'acceptation, et la CI ne fait pas tourner les tests en natif.
- **Impact** : si le natif casse, c'est la prod qui casse au push sur `master`, sans signal en amont.
- **Correction attendue** :
  1. Lancer `./mvnw -Pnative -DskipTests package` sur la branche.
  2. Démarrer le binaire et exercer au moins :
     - `POST /api/v1/matches/{id}/live-stats` avec la fixture `src/test/resources/live-stats/contract-example-request.json` ;
     - `GET` analyse du même match (lecture JSONB `events` par Hibernate, enums `Side`/`ActionCategory`) ;
     - `PUT /live-sessions/{id}/snapshot` puis `GET /api/v1/public/live/{code}` (converter) ;
     - un POST avec `"team":"MINE"` (handler 400).
  3. Consigner le résultat (commande, succès, smoke tests) dans la réponse au débat et cocher CA-10 dans le ticket.
- **Critère de validation** : le build natif est `BUILD SUCCESS`. Les 4 appels sur le binaire renvoient respectivement 201, 200 (JSON identique à `contract-example-analysis.json`), 200 et 400 avec `Invalid value 'MINE' at ...`.

### ARCH-002 — CA-0 non couvert : audit prod non réalisé, résultat absent du ticket [MAJEUR]
- **Catégorie** : persistance
- **Localisation** : `docs/tickets/MV-005-typer-vocabulaires-live-stats.md:32-36` ; `docs/reviews/2026-11-21-MV-005-typer-vocabulaires-live-stats/00-implementation.md:56`, `:74-116` ; `src/test/resources/audit/MV-005-ca0-audit.sql`
- **Constat** : la lecture stricte est implémentée. Aucune tolérance n'est codée : Hibernate FormatMapper lit `match_live_set_events.events`, et `LiveStatsSnapshotConverter.java:25` lit `live_sessions.snapshot`. Or le choix entre lecture stricte et lecture tolérante (décision Q2) dépend d'un audit prod qui n'a pas été lancé. Les requêtes sont prêtes et testées (`LiveVocabularyAuditIT`). L'ajout de A3 (snapshots) est pertinent, car `LiveStatsSnapshotConverter` devient lui aussi strict.
- **Règle** : CA-0 (« Avant le merge… Le résultat est consigné dans le ticket ») ; invariant 3 (perte d'accès aux données : une ligne legacy illisible rend l'analyse, les stats saison du joueur et l'overlay public inaccessibles).
- **Impact** : si A1 ou A3 > 0, après déploiement :
  - l'analyse du match concerné échoue ;
  - les stats saison de chaque joueur présent dans ce match échouent aussi, car `PlayerService` parcourt tous les matchs ;
  - l'overlay public de la session concernée échoue.
- **Correction attendue** :
  1. (Humain) Lancer en lecture seule sur la base Railway les requêtes A1, A2 et A3 de `00-implementation.md:77-110`.
  2. (Agent dev) Reporter les 3 compteurs dans le ticket : section dédiée ou ligne d'historique, et cocher CA-0.
  3. Si A1 > 0 ou A3 > 0 : implémenter la lecture tolérante, comme l'exige Q2. L'event fautif est ignoré par le score et les stats, sans 500. Ajouter l'IT exigé par CA-0 (ligne fautive chargée, `GET` analyse = 200).
- **Critère de validation** : le ticket contient les compteurs A1, A2 et A3. Si A1 = A3 = 0, rien d'autre à faire. Sinon, un IT insère une ligne hors vocabulaire en SQL natif (sur le modèle de `LiveVocabularyAuditIT`) et vérifie un 200 sur l'analyse et les stats saison.

## Dette existante remise en question

### ARCH-D01 — `IllegalArgumentException` mappée globalement en 409 [MAJEUR indicatif]
- **Catégorie** : api
- **Localisation** : `src/main/java/vasconcelos/volleymatch/config/GlobalExceptionHandler.java:33-41` ; lanceurs : `controller/LiveStatsController.java:34`, `service/AuthService.java:35-37`, `service/LiveStatsService.java:37`, `service/RefreshTokenService.java:54-57`, `service/EmailVerificationService.java:76`
- **Constat** : `IllegalArgumentException` est une exception JDK générique, utilisée ici comme exception métier « conflit ». Toute IAE levée par une librairie devient donc un 409 qui expose `ex.getMessage()`. C'est le cas par exemple de Hibernate quand son FormatMapper JSON échoue à lire un JSONB : de mémoire, il lève `IllegalArgumentException("Could not deserialize string to java type ...")`. Je ne l'ai pas vérifié sur Hibernate 7.4. Le message contiendrait alors un nom de classe Java. Autres écarts relevés : `LiveStatsController.java:34` fait de la validation dans le controller, et `RefreshTokenService` renvoie 409 pour un token introuvable ou expiré.
- **Règle** : CLAUDE.md « Erreurs : lever une exception de `exception/` (ou en créer une) » ; invariant 1 (pas de logique dans le controller). Modèle conforme : `BadRequestException` / `LiveSessionEndedException` (`GlobalExceptionHandler.java:73-76`, `:99-102`).
- **Aggravé par le diff : non vérifié.** Avec la lecture stricte, une ligne legacy hors vocabulaire pourrait remonter par ce handler (409 avec nom de classe) au lieu d'un 500. Ce n'est le cas que si l'IAE de Hibernate n'est pas traduite par Spring (`InvalidDataAccessApiUsageException`) avant d'arriver au handler. Ce n'est pas observable tant que CA-0 donne 0.
- **Correction suggérée (ticket séparé)** : créer `ConflictException` dans `exception/`, la mapper en 409, remplacer les IAE métier, puis supprimer le handler générique `IllegalArgumentException`. Déplacer le contrôle `matchId` de `LiveStatsController` vers `LiveStatsService` (`BadRequestException`, 400).

### ARCH-D02 — Le JSON stocké est un DTO : cycle `model.match` ↔ `dto.live` [MINEUR indicatif]
- **Catégorie** : conception
- **Localisation** : `src/main/java/vasconcelos/volleymatch/model/match/MatchLiveSetEvent.java:22`, `:57-59` (entité → `dto.live.LiveEventDto`) ; `model/live/LiveStatsSnapshotConverter.java:6` (→ `dto.live.LiveStatsRequest`) ; `dto/live/LivePlayerDto` → `model.match.VolleyPosition` (préexistant) ; nouveaux liens `dto/live/LiveEventDto.java:3`, `LiveActionDto.java:3`, `LiveSetDto.java:3` → `model.match`
- **Constat** : le format de stockage JSONB est le DTO d'API lui-même, d'où une dépendance entité → DTO qui préexiste au diff. Le diff ajoute des dépendances DTO → `model.match` (`Side`, `ActionCategory`), comme `VolleyPosition` le faisait déjà. Le cycle de packages existait donc avant le diff. La justification de la note (`00-implementation.md:8` : « Alternative écartée : `dto/live/`. Une entité dépendrait alors d'un package DTO ») est inexacte : `MatchLiveSetEvent` dépend déjà de `dto.live`. Le placement retenu reste néanmoins le bon : il suit `VolleyPosition`, et `Side` est un type de colonne JPA.
- **Aggravé par le diff : non.** Le diff n'ajoute aucune dépendance model → dto.
- **Piste (étape 2 du refactoring, hiérarchie `LiveEvent`)** : introduire un modèle de stockage propre au domaine live (records `model/match/stored/*` ou équivalent), mappé par MapStruct depuis les DTOs d'API. Le contrat HTTP et le format stocké pourront ainsi évoluer séparément.

## Questions ouvertes

### Q-A — `model/` héberge-t-il les vocabulaires du domaine ?
- **Question** : CLAUDE.md dit « `model/` → entités JPA uniquement ». Le diff y ajoute deux enums (`Side`, `ActionCategory`) et une classe de constantes (`LiveActionKeys`), sur le précédent de `VolleyPosition`, `MatchResult` et `LiveSessionStatus`. Le placement de `LiveActionKeys` hors de `service/` est aussi imposé par le test `LiveVocabularyLiteralsTest`, qui scanne `service/`.
- **Options** :
  1. Acter la pratique : modifier CLAUDE.md en « entités JPA et vocabulaires du domaine (enums, constantes de clés) ».
  2. Créer un package `domain/` (ou `model/vocabulary/`) pour les types non persistants, et y déplacer `ActionCategory` et `LiveActionKeys`.
  3. Laisser en l'état.
- **Recommandation** : option 1. Elle aligne la règle écrite sur cinq précédents cohérents, sans déplacement de code. Cette décision revient à l'humain, car elle touche CLAUDE.md.

### Q-B — Comportement HTTP attendu sur une ligne legacy illisible
- **Question** : en lecture stricte, le statut HTTP renvoyé quand un JSONB `events` hors vocabulaire est lu n'est pas épinglé par un test. Seul le converter du snapshot l'est, au niveau unitaire : `LiveStatsSnapshotConverterTest.java:49`. Le statut pourrait être 500, ou 409 via ARCH-D01.
- **Options** :
  1. Ne rien faire si CA-0 = 0 : plus aucune écriture non validée n'est possible, puisque les deux chemins d'écriture passent par la désérialisation typée et le validateur.
  2. Ajouter un IT qui insère une ligne fautive et vérifie que la réponse ne contient aucun nom de classe Java.
- **Recommandation** : option 1 si l'audit donne 0. Sinon, la lecture tolérante d'ARCH-002 rend la question sans objet.

## Ordre de traitement recommandé
1. ARCH-002 : action humaine (audit prod). Son résultat conditionne une éventuelle évolution du code (lecture tolérante) : à traiter en premier.
2. ARCH-001 : build natif et smoke tests, à lancer après ARCH-002 si celui-ci a entraîné du code, pour valider le natif sur l'état final.
3. ARCH-D01 et Q-A : hors MV-005 (ticket séparé, décision humaine).
