---
type: architecture-review
date: 2026-11-13
perimetre: commits bd673c1~1..bd673c1
base: master@bd673c1 (parent 71f8850)
verdict: A_CORRIGER
bloquants: 0
majeurs: 1
mineurs: 2
---

# Revue d'architecture — Événement « temps mort » dans les stats live, l'analyse et l'overlay public

## Synthèse
Le commit ajoute un événement neutre `action.key == "timeout"` (sans joueur, sans trajectoire, sans `scoredFor`) : validation dédiée dans `LiveStatsPayloadValidator`, repères `timeouts` par set dans l'analyse (`LiveStatsAnalysisService.buildTimeouts`), compteur `currentSet.timeouts` et bandeau `currentSet.activeTimeout` dans la vue publique (`LivePublicViewService`). Le changement s'inscrit bien dans l'architecture : logique en service, DTO records, aucune entité exposée, pas de migration requise (events stockés en `jsonb`), isolation inchangée (`findByMatch_IdAndMatch_User`), les trois docs front (`live-*.md`) sont à jour, tests unitaires + IT présents. Native : les nouveaux DTO de réponse sont atteignables depuis les types de retour génériques des controllers (`ApiResponse<LiveMatchAnalysisResponse>`, `ApiResponse<PublicLiveViewDto>`), et `LiveEventDto` (couvert par le hint `LiveStatsRequest` de `NativeConfig`) n'a pas changé de forme.
Point décisif : `buildTimeouts` positionne les temps morts en supposant les events stockés triés par `sequence`, alors que la vue publique trie explicitement et qu'aucune validation ne garantit cet ordre — l'analyse et l'overlay peuvent donc diverger pour un même snapshot.

## Constats

### ARCH-001 — `buildTimeouts` dépend de l'ordre de stockage, contrairement à la vue publique qui trie par `sequence` [MAJEUR]
- **Catégorie** : domaine
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/LiveStatsAnalysisService.java:165-184` (Javadoc l.167 « Events are expected in sequence order (as stored) »), appel l.51-58
- **Constat** : `buildTimeouts` parcourt `se.getEvents()` dans l'ordre de la liste persistée et calcule `afterPoint` / score au moment de l'appel à partir de cet ordre. Rien ne garantit cet ordre : `LiveStatsPayloadValidator.validateEvent` (`service/LiveStatsPayloadValidator.java:82-84`) ne vérifie que `sequence >= 1` (ni unicité ni tri), et `LiveStatsMapper.toSetEventEntity` (`mapper/LiveStatsMapper.java:40`) persiste la liste telle que reçue.
- **Règle** : le projet a déjà établi qu'un payload peut arriver non trié et le traite dans la vue publique : `LivePublicViewService.orderedEvents` (`service/LivePublicViewService.java:171-178`), couvert par `LivePublicViewServiceTest.should_order_events_by_sequence_when_payload_is_unordered` (`src/test/java/vasconcelos/volleymatch/LivePublicViewServiceTest.java:121`). Le nouveau code introduit une deuxième façon (non triée) de dériver la progression d'un set à partir des events.
- **Impact** : pour un même snapshot non trié, l'overlay (`activeTimeout`, `timeouts`) et le graphe d'analyse placent le temps mort à des moments différents ; un `afterPoint` faux est silencieux (aucune erreur côté API ni côté front).
- **Correction attendue** :
  1. Extraire le tri par `sequence` (nullsLast) dans un endroit partagé du domaine live (ex. classe package-private `service/LiveEvents` avec `static List<LiveEventDto> ordered(List<LiveEventDto>)`, cf. ARCH-002), et faire utiliser ce helper par `LivePublicViewService.orderedEvents`.
  2. Dans `LiveStatsAnalysisService.getMatchAnalysis` (l.53), trier `events` une seule fois via ce helper avant d'appeler `computeScopeStats`, `buildTimeline` et `buildTimeouts`.
  3. Corriger la Javadoc l.165-168 : l'appelant fournit des events triés par `sequence` (et non « as stored »).
  4. Alternative (voir Questions ouvertes n°1) : imposer l'ordre dans le validator — dans ce cas, une seule règle, et le tri défensif de la vue publique devient superflu.
- **Critère de validation** : nouveau test `LiveStatsAnalysisServiceTest.should_place_timeout_by_sequence_when_events_are_unordered` (events d'un set fournis dans le désordre, timeout de `sequence` 3 après deux points → `afterPoint == 2`, scores à l'appel corrects, `timeline` dans l'ordre des sequences) ; `./mvnw test` vert ; `LivePublicViewServiceTest.should_order_events_by_sequence_when_payload_is_unordered` toujours vert.

### ARCH-002 — Règle métier « est un temps mort » portée par le validator et consommée par deux services [MINEUR]
- **Catégorie** : conception
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/LiveStatsPayloadValidator.java:26-34` ; usages `service/LiveStatsAnalysisService.java:73`, `:174` ; `service/LivePublicViewService.java:128`
- **Constat** : `isTimeout` (classification d'un event) est un `static` package-private de `LiveStatsPayloadValidator`, appelé statiquement par `LiveStatsAnalysisService` et `LivePublicViewService`. Le validator devient le dépositaire du vocabulaire du domaine live (il l'était déjà pour `MINE` / `OPP`, importés statiquement par `LivePublicViewService.java:30-31`), tandis que `LiveStatsAnalysisService` continue d'utiliser les littéraux `"mine"` / `"opp"` (l.73, 177, 179).
- **Règle** : `CLAUDE.md` (« Extensions > classes utilitaires statiques ») ; invariant 7 (pas de deuxième façon de faire). Le rôle du validator est la validation structurelle (Javadoc `LiveStatsPayloadValidator.java:14-17`).
- **Impact** : couplage des services d'analyse et de diffusion à une classe de validation ; le prochain type d'event neutre (ex. remplacement) reproduira le motif et dispersera la sémantique des events.
- **Correction attendue** :
  1. Créer `service/LiveEvents` (final, constructeur privé) regroupant `MINE`, `OPP`, `TIMEOUT_KEY`, `isTimeout(LiveEventDto)` et le tri d'ARCH-001. Éviter d'ajouter une méthode `isTimeout()` sur le record `LiveEventDto` : elle risquerait d'être sérialisée comme propriété `timeout` dans le snapshot `jsonb` et la réponse API.
  2. Remplacer les appels `LiveStatsPayloadValidator.isTimeout(e)` et les imports statiques `LiveStatsPayloadValidator.MINE/OPP` par `LiveEvents` ; le validator l'utilise aussi.
  3. Remplacer les littéraux `"mine"` / `"opp"` de `LiveStatsAnalysisService` par ces constantes.
- **Critère de validation** : `grep -rn "LiveStatsPayloadValidator\.\(isTimeout\|MINE\|OPP\)" src/main` vide ; `./mvnw test` vert.

### ARCH-003 — Branche « temps mort neutre avec `scoredFor` non nul » non testée [MINEUR]
- **Catégorie** : tests
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/LiveStatsPayloadValidator.java:112` ; `src/test/java/vasconcelos/volleymatch/LiveStatsPayloadValidatorTest.java:131-147`
- **Constat** : `validateTimeout` rejette deux cas dans une seule condition (`category != neutral` **ou** `scoredFor != null`). Le test l.131 utilise `category = "point"` **et** `scoredFor = "mine"` : il ne prouve que la première moitié. Le cas `category = "neutral"` + `scoredFor = "mine"` — qui ferait compter un temps mort comme point dans `buildTimeline` et la vue publique si la règle régressait — n'est pas couvert.
- **Règle** : invariant 6 — règle métier nouvelle = test unitaire.
- **Impact** : une régression sur cette moitié de la règle passerait inaperçue et fausserait score et trajectoire.
- **Correction attendue** :
  1. Ajouter `LiveStatsPayloadValidatorTest.should_reject_when_neutral_timeout_has_scored_for` : event `new LiveEventDto("e1", 1, 1L, "mine", null, new LiveActionDto("timeout", "Temps mort", "neutral"), null, "mine")` → `BadRequestException` dont le message contient `"timeout"`.
- **Critère de validation** : le test passe ; il échoue si l'on retire `|| event.scoredFor() != null` à la l.112.

## Dette existante remise en question

### ARCH-D01 — `buildTimeline` et `computePlayerAnalysis` dépendent aussi de l'ordre de stockage [MINEUR]
- **Catégorie** : domaine
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/LiveStatsAnalysisService.java:149-163`, `:186-226`
- **Constat** : avant ce commit, la timeline de l'analyse était déjà construite dans l'ordre stocké, sans tri, contrairement à `LivePublicViewService.orderedEvents`.
- **Règle** : idem ARCH-001.
- **Impact** : courbe de progression potentiellement fausse pour un payload non trié.
- **Correction attendue** : couverte par l'étape 2 d'ARCH-001 (tri unique en entrée de `getMatchAnalysis`, y compris pour les events passés à `computePlayerAnalysis` si l'ordre y devient significatif).
- **Critère de validation** : test d'ARCH-001 vérifiant aussi la `timeline`.
- Aggravé par le diff : oui (le motif est propagé à `buildTimeouts` et formalisé dans la Javadoc).

## Questions ouvertes

1. **Où garantir l'ordre des events ?** Options : (a) tri défensif à la lecture (déjà fait par la vue publique, à étendre à l'analyse — ARCH-001) ; (b) contrat strict dans `LiveStatsPayloadValidator` (sequences uniques et croissantes par set, `400` sinon), avec mise à jour de `live-stats-api-contract.md` et `live-overlay-api-doc.md`. Recommandation : (a) à court terme, non cassant pour le front ; (b) ensuite si le front garantit déjà l'ordre, car c'est la seule option qui élimine aussi les doublons de `sequence`.
2. **Bandeau `activeTimeout` sur un set terminé** : il est calculé sur le dernier set même si `wonBy != null` ou la session terminée (`LivePublicViewService.java:121-136`, `:158-159`). Faut-il le forcer à `null` dans ces cas ? Choix produit ; recommandation : `null` si `set.wonBy() != null`.
3. **Divergence de référentiel** : `CLAUDE.md` racine décrit une structure (`model/` = entités **et** DTOs, « Data classes », « Pas de `!!` », « Extensions ») qui ne correspond pas au code réel (package `dto/`, records Java, Flyway, `ApiResponse`) ni au référentiel de l'agent architecte. Non tranché ici ; recommandation : aligner `CLAUDE.md` sur l'architecture réelle.

## Ordre de traitement recommandé
1. ARCH-002 — crée `LiveEvents`, point d'accueil du tri requis par ARCH-001.
2. ARCH-001 — tri unique dans `getMatchAnalysis` via `LiveEvents` ; corrige aussi ARCH-D01.
3. ARCH-003 — test isolé, indépendant des deux autres.
