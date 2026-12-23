---
id: MV-005
titre: Typer les vocabulaires fermés du payload live stats et renvoyer un 400 enveloppé sur JSON invalide
type: dette
statut: EN REVUE
priorite: moyenne
cree: 2026-11-21
maj: 2026-11-21
depend_de: [MV-001]
branche: feat/MV-005-typer-vocabulaires-live-stats
debat: docs/reviews/2026-11-21-MV-005-typer-vocabulaires-live-stats/
---

# MV-005 — Typer les vocabulaires fermés du payload live stats et renvoyer un 400 enveloppé sur JSON invalide

## Demande initiale
> « Oui » à la proposition suivante faite après analyse du code :
>
> Étape 1 du refactoring des actions du payload live stats : remplacer les vocabulaires fermés en String par des enums (Side MINE/OPP pour team/scoredFor/wonBy, ActionCategory POINT/FAULT/NEUTRAL/MALUS avec méthode scoredFor(actor) centralisant la règle point→équipe, faute→adversaire), regrouper dans une seule classe les clés d'action interprétées par le backend (ace, attaques, timeout, malus) en gardant `key` en String ouvert, et ajouter un handler HttpMessageNotReadableException → 400 enveloppé ApiResponse avec chemin JSON fautif (aujourd'hui un poste invalide renvoie un 400 Spring brut). Contrat JSON et stockage inchangés. Inclure aussi : rejeter un temps mort portant un player (contrat l'exige, validateTimeout ne le vérifie pas → joueur fantôme dans l'analyse). Risques : données match_live_set_events non validées avant MV-001 (audit SQL prod avant), @JsonProperty sur constantes d'enum en native image (build natif local obligatoire ou constantes nommées comme la valeur JSON comme VolleyPosition).

## Problème et valeur
Bénéfice direct pour l'équipe de dev, indirect pour le coach et le staff. La règle « point → équipe qui agit, faute → adversaire » et les valeurs `"mine"`/`"opp"`/`"point"`/`"fault"`/`"neutral"` sont recopiées en littéraux dans 5 classes : validateur, analyse, vue publique, stats saison joueur et rejeu. Chaque nouvelle action (timeout, malus) a obligé à retoucher tous ces endroits, et une faute de frappe compile sans erreur. Deux défauts visibles en découlent :
- un JSON mal typé (ex. poste invalide) renvoie un 400 Spring brut, hors enveloppe `ApiResponse` ;
- un temps mort qui porte un joueur est accepté, puis compté comme action de ce joueur dans l'analyse.

Après ce ticket, le vocabulaire fermé est typé et la règle point/faute n'existe qu'à un seul endroit. Le JSON échangé et le JSON stocké ne changent pas.

## User story
En tant que développeur backend, je veux que les vocabulaires fermés du payload live soient typés et la règle de score centralisée, afin d'ajouter une action ou corriger une règle en un seul endroit sans risque de divergence entre validation, overlay et analyse.

## Critères d'acceptation
- [ ] **CA-0** — Avant le merge, un audit SQL sur la prod (requête jointe au débat) parcourt `match_live_set_events.events` et compte :
  - les events dont `team`, `scoredFor` (s'il n'est pas null) ou `action.category` sortent du vocabulaire (`mine`/`opp`, `point`/`fault`/`neutral`/`malus`) ;
  - les temps morts dont `player` n'est pas null.

  Le résultat est consigné dans le ticket. S'il y a 0 event hors vocabulaire, la lecture reste stricte. Sinon, la lecture devient tolérante : une valeur inconnue est lue sans 500, et l'event est ignoré par le calcul du score et par les stats. Dans ce cas, un IT charge une ligne fautive et vérifie que l'analyse répond 200. Les temps morts avec joueur ne bloquent pas l'audit (couverts par CA-12).
- [x] **CA-1** — Étant donné un payload conforme au contrat actuel (`live-stats-api-contract.md`, exemple complet), quand il est envoyé à `POST /matches/{id}/live-stats` puis relu via `GET` analyse, alors la réponse JSON est identique à celle produite avant le ticket, à l'ordre des clés près (test de non-régression sur fixture).
- [x] **CA-2** — Étant donné un payload valide, quand il est enregistré, alors un IT vérifie par lecture SQL native que :
  - la colonne `match_live_set_events.won_by` contient `mine`, `opp` ou NULL (contrainte `chk_won_by` de V6) ;
  - le JSONB `events` contient les valeurs en minuscules (`"team":"mine"`, `"scoredFor":"opp"`, `"category":"point"`).
- [x] **CA-3** — Étant donné un snapshot de session live, quand il est écrit par `PUT /live-sessions/{id}/snapshot` puis lu par l'overlay public, alors le snapshot stocké et la vue publique gardent les mêmes valeurs en minuscules.
- [x] **CA-4** — Étant donné un event dont `team`, `scoredFor`, `wonBy` ou `action.category` a une valeur hors vocabulaire (ex. `"MINE"`), quand le payload est envoyé (POST live-stats ou PUT snapshot), alors :
  - la réponse est 400 `{ data: null, message: "Invalid value 'MINE' at sets[0].events[2].team", status: 400 }`, avec le chemin JSON (indices de tableau compris) et la valeur rejetée ;
  - rien n'est enregistré.
- [x] **CA-5** — Étant donné un `poste` invalide (cas existant `LiveSessionControllerIT` ~l.230), quand le payload est envoyé, alors la réponse est un 400 enveloppé dans `ApiResponse` au même format que CA-4, et le test vérifie le corps, pas seulement le statut.
- [x] **CA-6** — Étant donné un JSON syntaxiquement invalide ou un champ de type incorrect (`"sequence":"abc"`), quand il est envoyé sur n'importe quel endpoint, alors la réponse est un 400 enveloppé. Le message ne contient ni nom de classe Java (`vasconcelos.`, `java.`, `tools.jackson`), ni trace.
- [x] **CA-7** — Étant donné un event avec `action.key == "timeout"` et un `player` non null, quand le payload est envoyé (POST live-stats ou PUT snapshot), alors la réponse est 400 avec le message `"set N: event S: timeout must have player null"`.
- [x] **CA-8** — Étant donné un event dont `scoredFor` ne correspond pas à sa catégorie, quand il est envoyé, alors le 400 existant est conservé avec le même message. La règle est désormais calculée par `ActionCategory.scoredFor(actor)`, couverte par un test unitaire :

  | Catégorie | Acteur | `scoredFor` attendu |
  |---|---|---|
  | point | mine | mine |
  | point | opp | opp |
  | fault | mine | opp |
  | fault | opp | mine |
  | neutral | indifférent | null |
  | malus | indifférent | null |
- [x] **CA-9** — Plus aucun des littéraux `"point"`, `"fault"`, `"neutral"`, `"mine"`, `"opp"`, `"ace"` ou `"attack_*"` ne reste dans `service/` (validateur, `LiveStatsAnalysisService`, `LivePublicViewService`, `PlayerService`, `LiveSetReplay`). Les clés d'action interprétées par le backend sont regroupées dans une seule classe, et `VENUES` n'est défini qu'une fois.
- [x] **CA-10** — Les enums `Side` et `ActionCategory` ont des constantes nommées exactement comme leur valeur JSON (`mine`, `opp`, `point`, `fault`, `neutral`, `malus`), comme `VolleyPosition`, sans annotation Jackson sur les constantes. Le build natif (`./mvnw -Pnative -DskipTests package`) passe.
- [x] **CA-11** — Tous les tests existants passent, sans suppression ni désactivation, et les assertions sur les valeurs JSON (`"mine"`, etc.) restent valides. Pour une valeur non nulle invalide, l'ancien message du validateur est remplacé par celui du handler : les tests concernés sont adaptés.
- [x] **CA-12** — Étant donné une ligne `match_live_set_events` déjà en base contenant un temps mort avec un `player` de mon équipe, quand l'analyse du match et les stats saison de ce joueur sont calculées, alors le temps mort n'est compté ni dans `computePlayerAnalysis` (`LiveStatsAnalysisService.java:209`) ni dans `PlayerService`.

## Règles métier
- Score : `point` → `scoredFor = team` ; `fault` → `scoredFor = adversaire` ; `neutral` et `malus` → `scoredFor = null`. Sources : contrat `live-stats-api-contract.md` (EventPayload) et `LiveStatsPayloadValidator.java:140-145`.
- Temps mort : `player = null`, `trajectory = null`, `category = neutral`, `scoredFor = null`. Source : le contrat, ligne `player`. Le front envoie déjà `player: null` pour un temps mort ou un malus (`MatchVolleyFront/src/data/liveStatsPayload.ts:68`, `isTeamEvent`).
- `action.key` reste une String ouverte, car le catalogue d'actions est côté front. Seules les clés interprétées par le backend deviennent des constantes :
  - `ace` ;
  - `attack_pt`, `attack_no_pt`, `attack_fault` ;
  - `block_pt` ;
  - `serve_fault` ;
  - `good_recv`, `bad_recv`, `recv_fault` ;
  - `timeout`, `malus`.

  Usages actuels : `LiveStatsAnalysisService.java:40,125`, `PlayerService.java:100-106`, `LiveEventRules.java:15-16`.
- `wonBy` en base : `VARCHAR(4)` avec `CHECK (won_by IN ('mine','opp'))` (`V6__add_live_stats.sql:18-20`).

## Hors périmètre
- Étape 2 : la hiérarchie scellée `LiveEvent` (point/faute/neutre/timeout/malus), prévue dans un ticket ultérieur.
- Tout changement du contrat JSON ou du format de stockage ; aucune migration Flyway.
- Le typage de `action.key`, qui reste une String ouverte.
- Le passage de `venue` en enum : sa constante est seulement dédupliquée.
- Les DTOs de sortie restent en String pour ce ticket (hypothèse H2) : `PublicLiveViewDto` (`serving`, `activeTimeout`, `scoredFor`), `PublicSetDto.wonBy`, `LiveSetAnalysisDto.wonBy`.
- Le nettoyage des données legacy en base. L'audit (CA-0) sert seulement à choisir entre lecture stricte et lecture tolérante.

## Impacts
- **API / contrat front** :
  - Le JSON ne change pas.
  - Les 400 de désérialisation passent du format Spring brut à l'enveloppe `ApiResponse` (`Invalid value '<v>' at <chemin>`).
  - Un temps mort qui porte un joueur renvoie désormais 400.
  - Aucun impact sur le front : `unwrap` (`MatchVolleyFront/src/data/liveSessionApi.ts:90-96`) n'utilise pas le `message` du serveur et lève son propre message.
  - Docs à mettre à jour : la règle « temps mort : player null sinon 400 » et le format du 400 de désérialisation, dans `live-overlay-api-doc.md` (« Règles de validation ») et dans `live-stats-api-contract.md` (tableau des codes).
- **Données** :
  - Pas de migration.
  - Avec les enums, la lecture devient stricte à deux endroits : `match_live_set_events.events` (FormatMapper Hibernate) et `live_sessions.snapshot` (`LiveStatsSnapshotConverter`).
  - Les lignes écrites avant MV-001 n'ont jamais été validées, d'où l'audit bloquant (CA-0).
  - Avec des constantes en minuscules, `name()` écrit `mine`/`opp` dans `won_by`, conformément à `chk_won_by`. CA-2 garde la vérification, car cette contrainte CHECK n'existe pas dans les tests (create-drop).
- **Public / overlay** :
  - La vue publique ne change pas.
  - Chemin chaud (snapshot désérialisé à chaque GET public) : un enum ne coûte pas plus qu'une String, donc pas d'impact attendu.
- **Autres** :
  - Native image : aucune annotation Jackson sur les enums (décision Q4), donc aucun hint à ajouter.
  - Les nouveaux types imbriqués dans `LiveStatsRequest` sont couverts par `BindingReflectionHintsRegistrar` (`NativeConfig.java:30`).
  - Tout nouveau code JSON utilise Jackson 3 (`tools.jackson.*`).

## Hypothèses
- H1 : `PlayerService` (stats saison par joueur, `PlayerService.java:85-110`) entre dans le périmètre. Il contient aussi les littéraux `"point"`, `"fault"`, `"ace"` et `"mine"`, mais n'était pas listé dans la proposition.
- H2 : les DTOs de sortie restent en String, alimentés par `name()` de l'enum. Leur typage est à reprendre en étape 2.
- H3 : pour une valeur non nulle invalide, Jackson rejette le payload avant le validateur, donc c'est le message du handler (CA-4) qui s'affiche. Les valeurs `null` gardent le message du validateur.

## Décisions
| Question | Décision | Par | Date |
|---|---|---|---|
| Q1 — Temps mort avec joueur | Rejet 400 `timeout must have player null` à l'écriture ; l'analyse et les stats joueur ignorent ce joueur sur les lignes déjà en base | Utilisateur | 2026-11-21 |
| Q2 — Données legacy non validées | Audit SQL prod bloquant avant le merge ; lecture stricte s'il trouve 0 ligne hors vocabulaire, sinon lecture tolérante | Utilisateur | 2026-11-21 |
| Q3 — Format du 400 de désérialisation | `{ data: null, message: "Invalid value 'x' at sets[0].events[2].team", status: 400 }`, sans nom de classe Java ni trace | Utilisateur | 2026-11-21 |
| Q4 — Nommage des constantes d'enum | Constantes nommées comme la valeur JSON (`mine`, `opp`, `point`…), comme `VolleyPosition`, sans annotation Jackson | Utilisateur | 2026-11-21 |
| CRIT-008 — Chemin JSON du 400 sur le PUT snapshot | CA-4 : chemin depuis la racine du body, donc préfixe `payload.` sur le PUT snapshot (ex. `payload.sets[0].events[0].team`) | Utilisateur | 2026-11-21 |
| Q-A — Enums de vocabulaire dans `model/` | Placement conservé dans `model/match` ; CLAUDE.md précisé : `model/` héberge aussi les enums de vocabulaire du domaine | Utilisateur | 2026-11-21 |

## Risques
- Une donnée legacy hors vocabulaire en base provoquerait un 500 à la lecture après déploiement. Mitigation : audit bloquant (CA-0), avec passage en lecture tolérante si l'audit trouve des lignes.
- Le mapping de l'enum vers la colonne `won_by` pourrait violer `chk_won_by`. Risque faible avec des constantes en minuscules ; CA-2 le vérifie quand même en SQL natif.
- La sérialisation des enums pourrait ne casser qu'en natif. Risque faible sans annotation (Q4) ; CA-10 exige un build natif vert.
- Une ancienne version de l'app mobile qui enverrait un temps mort avec joueur recevrait un 400 au moment de « Envoyer et terminer », et l'utilisateur perdrait sa saisie. Risque accepté (Q1), car le front actuel envoie `null` (`liveStatsPayload.ts:68`).

## Historique
| Date | Statut | Événement |
|---|---|---|
| 2026-11-21 | BROUILLON | Création depuis la demande utilisateur |
| 2026-11-21 | PRÊT | Q1 à Q4 tranchées par l'utilisateur (recommandations retenues) |
| 2026-11-21 | EN COURS | Débat lancé, branche feat/MV-005-typer-vocabulaires-live-stats, base 74f3cbb |
| 2026-11-21 | EN REVUE | Implémentation terminée (375 tests verts), relecture round 1 |
| 2026-11-21 | EN REVUE | Débat terminé : ARBITRAGE REQUIS (audit prod CA-0, CRIT-008, Q-A), 2 rounds, build natif + 11/11 smoke OK, voir docs/reviews/2026-11-21-MV-005-typer-vocabulaires-live-stats/ |
