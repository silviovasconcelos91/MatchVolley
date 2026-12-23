---
type: architecture-review
date: 2026-12-23
round: 2
perimetre: diff courant (git diff 416120f + fichiers non suivis), ticket MV-006, corrections du round 1
base: feat/MV-006-partager-equipe-entre-comptes@416120f (modifications non commitées)
verdict: CONFORME
bloquants: 0
majeurs: 0
mineurs: 1
---

# Revue d'architecture, round 2 — MV-006 partager une équipe entre comptes

## Synthèse
ARCH-001, ARCH-002 et ARCH-004 sont corrigés dans le code. ARCH-003 reste ouvert jusqu'au résultat du build natif de l'état final. Les quatre questions sont closes.

Un nouveau constat mineur (ARCH-101) : une phrase de `CLAUDE.md`, issue de mon propre texte, ne correspond pas tout à fait au code.

Lecture seule : ni test ni build lancé par cette revue. `target/orch.log` affiche 464 tests, 0 échec.

## Verdicts

| ID | Verdict | Justification |
|----|---------|---------------|
| ARCH-001 | VALIDÉ | `TeamAccessService.java:73-77` décide des stats de saison, `PlayerService` l'appelle. Javadoc complétée (`:24-30`), cas propriétaire et membre testés (`TeamAccessServiceTest.java:120`). `requireCanRemoveMember` suit la même logique. Mon `grep` de validation était mal conçu (opérateur à la ligne suivante) ; vérifié à la lecture |
| ARCH-002 | VALIDÉ | `TeamMemberServiceTest` couvre les cas demandés et l'ordre verrou, sessions, suppression. `LiveStatsServiceTest.java:150` et `:164` couvrent `deleteMatch` |
| ARCH-003 | REPORT ACCEPTÉ, ouvert | Build du premier état réussi selon le coordinateur, qui vérifie celui de l'état final. Depuis : une route et une requête JPQL modifiée, sans nouvelle entité ni nouveau DTO. À clore avant `master` |
| ARCH-004 | VALIDÉ | Javadoc sur `MatchRepository.java:23` et `TeamMemberRepository.java:25`. Le `grep` renvoie les trois méthodes attendues |
| ARCH-D01 | REPORT ACCEPTÉ | Dette antérieure, suivie par PERF-001 |

## Questions du round 1

| Question | État |
|----------|------|
| Q1 — contrôle après chargement par `id` | Close, option A : ce motif reste dans `TeamAccessService` |
| Q2 — quitter une équipe | Close. `DELETE /teams/{id}/members/me` convient : le segment littéral l'emporte sur `{userId}`, et `me` n'est pas un UUID. Codes 200, 404 et 409 testés et documentés, même code que le retrait (`endMembership`) |
| Q3 — espaces autour du pseudo | Close. Espaces retirés à l'inscription ; un ancien compte est trouvé par saisie exacte. Chercher d'abord sans espaces est le bon ordre. Reste assumé : si `"coach"` et `"coach "` existent, le second ne peut pas être ajouté |
| Q4 — `CLAUDE.md` | Close, sous réserve d'ARCH-101 |

## Correspondance entre `CLAUDE.md`, le code et les docs
- **Droits d'un membre** : conformes (lecture de l'équipe, de l'effectif, des matchs et des stats ; saisie de matchs).
- **`/players` et rattachement réservés au propriétaire** : conforme (`PlayerService#findOwnedTeams`).
- **`:addMember` limitée bien qu'elle exige un JWT** : conforme (`RateLimitFilter`).
- **Liste des contrats (ligne 5)** : les fichiers cités existent. `team-sharing-api-doc.md`, `live-overlay-api-doc.md` et `auth-api-doc.md` décrivent le départ, le masquage des noms et le retrait des espaces.
- **Sessions live** : écart de formulation, voir ARCH-101.

## Autres changements relus
Le masquage des noms (`LiveSessionService#revokeSessionsOf`) est au bon endroit et sous verrou. Il ne prolonge pas une session déjà terminée, et l'ETag change avec `showPlayerNames`. L'ordre des verrous est inchangé. Pas de nouvel écart.

## Nouveau constat

### ARCH-101 — `CLAUDE.md` attribue tout le droit sur les sessions live à `TeamAccessService` [MINEUR]
- **Catégorie** : conception
- **Localisation** : `CLAUDE.md:56` ; `src/main/java/vasconcelos/volleymatch/service/LiveSessionService.java:179` ; `src/main/java/vasconcelos/volleymatch/service/TeamAccessService.java:25-26`
- **Constat** : `CLAUDE.md` dit que le droit sur les sessions live se décide dans `TeamAccessService`, « jamais dans un autre service ». Or `LiveSessionService#isDriver` vérifie que le compte a créé la session, puis demande à `TeamAccessService` s'il a encore accès à l'équipe. La Javadoc de `TeamAccessService` fait le même raccourci. La formule vient de mon texte du round 1.
- **Règle** : CA-11, une session est pilotée par son seul créateur. Le code est correct, c'est le texte qui est imprécis.
- **Impact** : un agent qui suit `CLAUDE.md` à la lettre pourrait signaler `isDriver` comme un écart, ou croire que `canAccess` suffit pour piloter une session.
- **Correction attendue** :
  1. Dans `CLAUDE.md:56`, remplacer « sur une équipe, ses matchs ou ses sessions live se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`) » par « sur une équipe et ses matchs se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`). Une session live n'est pilotée que par son créateur (`LiveSessionService`), tant qu'il a accès à l'équipe ». L'utilisateur a approuvé le texte actuel : lui signaler cette précision.
  2. Aligner la Javadoc de `TeamAccessService` : la classe décide de l'accès à l'équipe et à ses matchs ; `LiveSessionService` y ajoute la condition de créateur.
- **Critère de validation** : relecture ; aucun changement de comportement ni de test.

## Encore ouverts
- **ARCH-003** : résultat du build natif de l'état final, avant `master`.
- **ARCH-101** : précision de texte, non bloquante.
