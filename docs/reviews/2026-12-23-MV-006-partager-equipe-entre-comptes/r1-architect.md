---
type: architecture-review
date: 2026-12-23
perimetre: diff courant (git diff 416120f + fichiers non suivis), ticket MV-006
base: feat/MV-006-partager-equipe-entre-comptes@416120f (modifications non commitées)
verdict: CONFORME
bloquants: 0
majeurs: 0
mineurs: 4
---

# Revue d'architecture — MV-006 partager une équipe entre comptes

## Synthèse
Le changement ajoute les appartenances (`team_members`), l'auteur d'un match (`matches.recorded_by_user_id`) et quatre endpoints. L'accès à une équipe, à ses matchs et à ses sessions live est décidé dans `TeamAccessService`.

La conception s'inscrit dans l'architecture : controllers sans logique, mapping par MapStruct, erreurs par exceptions métier, pas de cycle entre services, `matches.user_id` garde son sens. Aucune fuite entre comptes trouvée.

Restent quatre écarts mineurs. Les deux à retenir : un morceau de la règle de partage vit dans `PlayerService` (ARCH-001), et le build natif est à lancer avant `master` (ARCH-003).

**Vérifié sans écart** (lecture seule, aucun test ni build lancé par cette revue) :
- **V12 et entités** : types, nullabilité, contrainte unique et clés étrangères concordent avec `TeamMember` et `Match.recordedBy`. `TIMESTAMPTZ` est cohérent avec `Instant`. L'essai avec `ddl-auto=validate` est rapporté par le développeur, je ne l'ai pas rejoué.
- **Associations** : `EAGER` explicite sur les trois nouvelles, conforme à `CLAUDE.md`. `EntityFetchTypeTest` découvre les entités par scan, donc `TeamMember` est couvert.
- **Hints natifs** : aucun manquant repéré. Pas de projection `new ...` ni de convertisseur ; les DTOs sont dans les signatures des controllers.
- **Verrous** : ordre constant (appartenance, puis session), pas d'interblocage trouvé à la lecture.
- **Critères d'acceptation** : CA-1 à CA-22 ont chacun un test, CA-23 est couvert par les documents.

## Constats

### ARCH-001 — Une partie de la règle de partage est décidée dans `PlayerService` [MINEUR]
- **Catégorie** : conception
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/PlayerService.java:88-93` et `:173-180` ; `src/main/java/vasconcelos/volleymatch/service/TeamAccessService.java:22-27`
- **Constat** : `canReadStatsOf` décide elle-même ce qu'un membre peut lire : le propriétaire lit ses joueurs, un membre ceux de l'équipe partagée. De plus, `findOwnedTeams` interroge `teamRepository` avec l'utilisateur courant pour décider d'un accès. Or la Javadoc de `TeamAccessService` se dit « the only place that decides », et la note du développeur affirme que les services métier n'interrogent plus `teamRepository` à cette fin.
- **Règle** : règle d'accès définie à un seul endroit (section Risques du ticket). Exemple conforme : `LiveStatsAnalysisService.java`, qui appelle seulement `teamAccessService.requireLiveStats`.
- **Impact** : le comportement actuel est correct et testé. Mais une évolution des droits d'un membre faite dans `TeamAccessService` oublierait les stats de saison.
- **Correction attendue** :
  1. Déplacer le corps de `canReadStatsOf` dans `TeamAccessService`, par exemple `boolean canReadPlayerStats(Long playerId, AccessibleTeam accessible, AppUser user)`, en y injectant `PlayerRepository`. `PlayerService` l'appelle et garde son `NoSuchElementException("Player not found: ...")`.
  2. Laisser `findOwnedTeams` en place : son filtre propriétaire est dans la requête, et CA-20 veut 404 pour un membre, alors que `requireOwnedTeam` répondrait 403.
  3. Compléter la Javadoc de `TeamAccessService` : un membre lit les stats des joueurs actuellement dans l'équipe ; le rattachement d'un joueur à des équipes (`teamIds`) reste filtré par propriétaire dans `PlayerService`.
- **Critère de validation** : `grep -rn "TeamAccess.OWNER ?" src/main/java` ne renvoie que `TeamAccessService`. Un cas propriétaire et un cas membre dans `TeamAccessServiceTest`. `PlayerServiceTest` et `TeamSharingIT` restent verts.

### ARCH-002 — Pas de test unitaire pour `TeamMemberService` ni pour `deleteMatch` [MINEUR]
- **Catégorie** : tests
- **Localisation** : `src/main/java/vasconcelos/volleymatch/service/TeamMemberService.java:47-87` ; `src/main/java/vasconcelos/volleymatch/service/LiveStatsService.java:70-74`
- **Constat** : il n'existe pas de `TeamMemberServiceTest`, et `LiveStatsServiceTest` ne couvre pas `deleteMatch`. Ces règles ne sont prouvées que par `TeamSharingIT` et `TeamSharingConcurrencyIT`.
- **Règle** : `CLAUDE.md`, section Tests : unitaires `XxxTest` en Mockito, sans Spring. Exemples conformes : `TeamServiceTest`, et `TeamAccessServiceTest` ajouté par ce diff.
- **Impact** : faible, car les règles sont couvertes en intégration. Une régression n'est toutefois visible qu'avec PostgreSQL démarré.
- **Correction attendue** :
  1. Créer `src/test/java/vasconcelos/volleymatch/TeamMemberServiceTest.java` avec ces cas : espaces retirés du pseudo ; pseudo vide (400) ; pseudo du propriétaire et compte déjà membre (`ConflictException`) ; `DataIntegrityViolationException` traduite en `ConflictException` ; membre visant un autre compte (`ForbiddenException`) ; retrait qui appelle `endSessionsOf` puis supprime l'appartenance.
  2. Ajouter à `LiveStatsServiceTest` la suppression d'un match avec et sans `MatchLiveSession`, et le refus qui ne supprime rien.
- **Critère de validation** : `./mvnw test -Dtest=TeamMemberServiceTest,LiveStatsServiceTest` passe.

### ARCH-003 — Build natif à lancer avant la fusion dans `master` [MINEUR]
- **Catégorie** : native
- **Localisation** : `docs/reviews/2026-12-23-MV-006-partager-equipe-entre-comptes/00-implementation.md` (« Build natif non lancé ») ; `src/main/java/vasconcelos/volleymatch/model/team/TeamMember.java:23-47` ; `src/main/java/vasconcelos/volleymatch/repository/TeamMemberRepository.java:17-35`
- **Constat** : le diff ajoute une entité, une association `EAGER` nullable et des requêtes avec verrou, sans essai en natif. Le développeur le signale lui-même.
- **Règle** : `CLAUDE.md` : « Si doute, builder en natif localement avant de pousser sur `master` ». Les motifs ont des précédents (`LiveSession` pour `@ConcreteProxy` et `EAGER`, `LiveSessionRepository#findByIdForUpdate` pour le verrou), donc le risque est faible.
- **Impact** : la CI ne teste qu'en JVM. Une erreur propre au natif n'apparaîtrait qu'au build ou en production.
- **Correction attendue** :
  1. Avant la fusion, lancer `./mvnw -Pnative -DskipTests package`.
  2. Démarrer le binaire sur une base jetable et exercer : ajout d'un membre, liste des membres, `GET /teams`, enregistrement d'un match par le membre, `GET /teams/{id}/matches`, retrait, suppression du match.
- **Critère de validation** : build réussi, parcours sans 500, résultat noté dans le dossier de revue.

### ARCH-004 — Requêtes sans filtre d'utilisateur, non signalées comme telles [MINEUR]
- **Catégorie** : isolation
- **Localisation** : `src/main/java/vasconcelos/volleymatch/repository/MatchRepository.java:23-25` ; `src/main/java/vasconcelos/volleymatch/repository/TeamMemberRepository.java:25-26`
- **Constat** : `findByIdForUpdate` et `findAllByTeam` ne filtrent pas par utilisateur, et rien ne l'indique. Leurs appelants actuels contrôlent bien l'accès (`TeamAccessService.java:83-88`, `TeamMemberService.java:41`).
- **Règle** : filtrage par l'utilisateur courant (`CLAUDE.md`, Sécurité / multi-tenant). Exemple conforme dans ce même diff : `MatchLiveSessionRepository.java:15`, dont la Javadoc dit « Does not check who asks » et nomme la méthode à utiliser.
- **Impact** : un futur appelant peut utiliser ces méthodes en croyant l'accès vérifié.
- **Correction attendue** :
  1. Ajouter à `MatchRepository#findByIdForUpdate` une Javadoc du même type, qui renvoie à `TeamAccessService#requireOwnedMatchForUpdate`.
  2. Faire de même sur `TeamMemberRepository#findAllByTeam`, avec `TeamAccessService#requireOwnedTeam`.
- **Critère de validation** : `grep -rn "Does not check who asks" src/main/java` renvoie les trois méthodes.

## Dette existante remise en question

### ARCH-D01 — `GET /teams` charge les joueurs équipe par équipe [MINEUR]
- **Catégorie** : persistance
- **Localisation** : `src/main/java/vasconcelos/volleymatch/model/team/Team.java:52-54` ; `src/main/java/vasconcelos/volleymatch/repository/TeamRepository.java:16-21`
- **Constat** : `Team.players` est `LAZY` et lu par le mapper pour chaque équipe. Les rôles de chaque joueur (`Player.roles`) s'y ajoutent.
- **Règle** : surveiller les N+1 sur les listes.
- **Impact** : le nombre de requêtes croît avec les équipes et les joueurs.
- **Correction attendue** : ticket séparé ; l'analyse chiffrée est dans `r1-perf.md` (PERF-001).
- **Critère de validation** : celui de PERF-001.
- **Aggravé par le diff** : oui, en volume seulement (les équipes partagées s'ajoutent à la liste). Le développeur l'a déclaré hors périmètre.

## Questions ouvertes

### Q1 — Contrôle d'accès après chargement par `id`
Mes consignes d'architecture demandent un filtre dans la requête. `TeamAccessService` charge par `id`, puis vérifie (`:48`, `:66`, `:76`, `:84`).
- **Option A** : accepter ce motif, dans cette classe uniquement.
- **Option B** : une requête filtrée par cas, avec une seconde requête pour distinguer 403 et 404.

**Recommandation : A.** Le ticket impose de distinguer membre (403) et tiers (404), ce qu'une requête filtrée seule ne permet pas. Rien n'est renvoyé avant le contrôle, et les listes restent filtrées en SQL.

### Q2 — Un membre ne peut pas obtenir son `userId` pour quitter l'équipe
CA-15 est respecté, mais seul `POST /auth:register` renvoie cet identifiant (`team-sharing-api-doc.md:104`). Après une simple connexion, le front ne peut donc pas proposer « quitter l'équipe ».
- **Option A** : ajouter `POST /teams/{id}:leave`, sans identifiant, qui réutilise `removeMember` avec l'utilisateur courant.
- **Option B** : ajouter un endpoint « mon compte ».
- **Option C** : livrer en l'état, avec un ticket de suite.

**Recommandation : A**, conforme au style `ressource:action` et peu coûteuse. Elle ajoute un endpoint au contrat du ticket : décision de l'utilisateur, de préférence avant que le front ne démarre.

### Q3 — Pseudos enregistrés avec des espaces en début ou fin
L'inscription les accepte (`AuthService#validateRegistration`), mais `:addMember` les retire : ces comptes ne peuvent pas être ajoutés.
- **Option A** : retirer les espaces à l'inscription, après avoir compté les comptes existants concernés.
- **Option B** : ne rien changer.

**Recommandation : A, dans un ticket séparé.**

### Q4 — Texte proposé pour `CLAUDE.md`
**Avis : favorable sur le fond, avec trois ajustements**, sous réserve de l'accord de l'utilisateur.
- « Tout accès [...] passe par `TeamAccessService` » est trop absolu : `PlayerService#findOwnedTeams` et la vue publique par code n'y passent pas.
- « Les joueurs ne sont pas partagés » peut tromper : un membre voit l'effectif dans `TeamDto.players` et les stats de saison. Ce sont les endpoints `/players` qui restent réservés au propriétaire.
- `:addMember` exige un JWT, alors que la phrase sur `RateLimitFilter` parle des routes publiques. Il faut le préciser.

Texte recommandé :
> Exception : une équipe partagée (`team_members`) ouvre à ses membres la lecture de l'équipe, de son effectif, de ses matchs et de leurs stats, et la saisie de matchs. Le droit d'un compte authentifié sur une équipe, ses matchs ou ses sessions live se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`). `/players` et le rattachement d'un joueur à une équipe restent réservés au propriétaire.

> `RateLimitFilter` limite aussi `teams/{id}:addMember`, bien qu'elle exige un JWT : sa réponse révèle si un pseudo existe.

À ajouter ligne 5 : les contrats sont dans `live-*.md`, `auth-api-doc.md` et `team-sharing-api-doc.md`.

## Ordre de traitement recommandé
1. ARCH-001 (déplace du code, à faire avant les tests).
2. ARCH-004 (Javadoc, indépendant).
3. ARCH-002 (après ARCH-001).
4. ARCH-003 (en dernier, sur le code final, avant la fusion).

Q2, si l'option A est retenue, se traite avant ARCH-002 et ARCH-003.
