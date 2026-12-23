---
type: perf-review
round: 1
bloquants: 0
majeurs: 0
mineurs: 2
---
# Revue performance — MV-005

> Enregistré par l'orchestrateur : l'agent perf n'a pas le droit d'écrire de rapport .md, il l'a renvoyé en texte.

Relecture du code uniquement, sans test ni comptage SQL lancés : le diff ne touche aucune requête et les 375 tests sont verts (vérifié par l'orchestrateur). Build natif non lancé.

## Synthèse
- **Overlay public** : flux inchangé. `findHeader` (projection sans snapshot) répond en 304 via l'ETag, `findView` n'est appelé que sur changement de révision. Un seul tri par set, O(n log n) sur ~300 events. Les `==` sur enum remplacent des `String.equals` : effet neutre.
- **Désérialisation des enums** : table de recherche construite une fois par Jackson, puis un accès hash par valeur (~900 pour 300 events), négligeable. `LiveStatsSnapshotConverter` garde son `JsonMapper` statique, sur lequel `FAIL_ON_NUMBERS_FOR_ENUMS` ne s'applique pas (seulement le mapper Spring, donc les corps HTTP). Le FormatMapper Hibernate de `events` a un coût du même ordre.
- **`isMyPlayerAction`** : 5 tests O(1) dans des boucles existantes, ~10⁴ appels par analyse au pire, négligeable.
- **PlayerService** : même schéma de requêtes.
- **Handler d'erreur** : aucun état ; la valeur rejetée est tronquée à 50 caractères ; `findCause` est protégé contre une cause qui se référence elle-même.
- **Native image** : enums sans annotation comme `VolleyPosition`, couverts par `BindingReflectionHintsRegistrar` via `LiveStatsRequest` (`NativeConfig:30`). `@Enumerated(STRING)` suit le schéma de `LiveSession.status`. Build natif recommandé avant push sur `master`.

### PERF-001 — Replay recalculé à chaque changement de révision, sans cache [MINEUR]
- **Localisation** : `service/LivePublicViewService.java`, `computeState`.
- **Constat** : quand la révision change, chaque spectateur recalcule la vue complète. Comportement antérieur à MV-005.
- **Chiffrage** : ~300 events en O(n log n), au plus de l'ordre de la ms, négligeable face à la désérialisation. Rate limit de 120/min par client.
- **Correction proposée** : aucune.

### PERF-002 — `switch (e.action().key())` sans garde sur clé nulle [MINEUR]
- **Localisation** : `service/PlayerService.java`, `toStats`.
- **Constat** : un switch sur une String nulle lève une NPE. Comportement antérieur, signalé parce que le diff touche ces lignes.
- **Chiffrage** : aucun impact perf. Risque de robustesse sur une ligne stockée sans `key`.
- **Question au développeur** : le validateur garantit-il `action.key` non nul à l'écriture ? Si oui, point clos.

## Critères d'acceptation
Aucun CA mal couvert du point de vue performance.

## Résultat
0 bloquant, 0 majeur, 2 mineurs. Aucune correction exigée ; PERF-002 attend seulement la confirmation du développeur.
