---
type: architecture-review
date: 2026-12-23
perimetre: diff courant (git diff a6841ef + fichiers non suivis), ticket MV-007
base: feat/MV-007-attribuer-role-membre-equipe@a6841ef (modifications non commitées)
verdict: CONFORME
bloquants: 0
majeurs: 0
mineurs: 1
---

# Revue d'architecture — MV-007 rôle de chaque membre d'une équipe

## Synthèse
Le changement ajoute un rôle par membre (`RECORDER` ou `VIEWER`), un `PATCH` pour le modifier, et arrête la saisie dès le passage en `VIEWER`.

Il s'inscrit dans l'architecture de MV-006 : même classe d'accès, même ordre de verrous, même arrêt des sessions live. Aucun droit d'écriture oublié pour un `VIEWER` n'a été trouvé.

Un seul constat, mineur : le build natif est à lancer avant `master`. Le texte proposé pour `CLAUDE.md` demande une correction (Q1).

## Points demandés

**Droits par rôle dans `TeamAccessService` seulement : oui.**
- Aucun autre service ne compare un rôle pour décider d'un droit. `TeamMemberService#changeRole` et `LiveSessionService#isDriver` appellent `canRecord`.
- Les autres usages hors de cette classe ne sont pas des droits par rôle : rôle par défaut à l'ajout (`TeamMemberService.java:67`), 409 du propriétaire qui veut partir (`:103`), valeur `OWNER` renvoyée après un contrôle ou une création (`TeamService.java:72` et `:98`).
- `findTeamForRecording` renvoie vide pour un tiers et lève un 403 pour un `VIEWER`. Ce double contrat est documenté et justifié : il préserve les codes historiques des tiers.

**Deux enums `TeamRole` et `TeamAccess` : utiles, à garder.**
- `TeamRole` est ce qu'on attribue et stocke, `TeamAccess` ce que voit le compte connecté. `OWNER` ne peut donc être ni reçu en JSON, ni enregistré, sans contrôle à écrire.
- Le coût est une seule conversion (`accessOf`). Les `switch` sans `default` obligent à décider des droits de tout nouveau rôle.

**Contrat et docs : cohérents avec le code.** Les trois documents décrivent les nouveaux 403, le `PATCH`, le rôle par défaut et la saisie acceptée si le droit est rendu (CA-17). `PATCH` est déjà autorisé par la configuration CORS (`SecurityConfig.java:75`).

**Entité et V13 : concordantes.** `VARCHAR(20) NOT NULL` correspond à `@Enumerated(STRING)`, `nullable = false, length = 20`. La contrainte `CHECK` porte les deux valeurs de l'enum. Les membres existants deviennent `RECORDER`, puis la valeur par défaut est retirée : bon choix. V12 n'est pas modifiée. L'essai avec `ddl-auto=validate` est rapporté par le développeur, je ne l'ai pas rejoué.

**Associations** : aucune nouvelle, la règle `EAGER` de `CLAUDE.md` reste respectée.

**Critères d'acceptation** : CA-1 à CA-16 ont chacun un test, CA-17 est couvert par les documents. CA-15 est testé dans les deux ordres.

**Verrous** : le rôle est lu sur la ligne verrouillée, et l'ordre appartenance puis sessions est conservé. Pas d'interblocage trouvé à la lecture.

## Constats

### ARCH-001 — Build natif à lancer avant la fusion dans `master` [MINEUR]
- **Catégorie** : native
- **Localisation** : `docs/reviews/2026-12-23-MV-007-attribuer-role-membre-equipe/00-implementation.md` (« Build natif non lancé ») ; `src/main/java/vasconcelos/volleymatch/repository/TeamMemberRepository.java:18-28` ; `src/main/java/vasconcelos/volleymatch/model/team/TeamMember.java:51-54`
- **Constat** : le diff ajoute un attribut enum à une entité, une requête JPQL qui renvoie un enum seul et un enum lu en JSON. Rien n'a été essayé en natif, le développeur le signale.
- **Règle** : `CLAUDE.md` : « Si doute, builder en natif localement avant de pousser sur `master` ». Aucun hint manquant repéré : l'enum est dans des DTOs de signatures de controller, et `LiveSession.status` est un précédent pour l'attribut d'entité.
- **Impact** : la CI ne teste qu'en JVM. Une erreur propre au natif n'apparaîtrait qu'au build ou en production.
- **Correction attendue** :
  1. Lancer `./mvnw -Pnative -DskipTests package` sur l'état final.
  2. Démarrer le binaire sur une base jetable et exercer : `:addMember` avec et sans `role`, puis avec `OWNER` (400 attendu) ; `GET /teams` et `GET /teams/{id}` par un membre ; `PATCH` du rôle avec une session live en cours ; enregistrement d'un match par un `VIEWER` (403 attendu).
- **Critère de validation** : build réussi, parcours sans 500, résultat noté dans le dossier de revue.

## Dette existante remise en question
Aucune nouvelle. Le chargement des joueurs équipe par équipe dans `GET /teams` reste suivi par PERF-001 de MV-006. Ce diff n'y ajoute qu'une requête fixe.

## Questions ouvertes

### Q1 — Texte proposé pour `CLAUDE.md`
**Avis : favorable, avec une correction.** « Un `VIEWER` reçoit 403 à toute écriture » est inexact : il peut quitter l'équipe (`DELETE /teams/{id}/members/me`, 200, CA-9), et `/players` lui répond 404 sur un joueur du propriétaire. Un agent pourrait en déduire que le départ doit être bloqué.

Le reste est juste, dont la condition de pilotage d'une session live. La ligne actuelle de `CLAUDE.md` devient fausse avec ce diff, car elle ouvre la saisie à tous les membres : à mettre à jour avec l'accord de l'utilisateur, avant la fusion.

Texte recommandé :
> Exception : une équipe partagée (`team_members`) ouvre à ses membres la lecture de l'équipe, de son effectif, de ses matchs et de leurs stats. Saisir un match ou mener une session live demande le rôle `RECORDER` ; un `VIEWER` reçoit 403. Le droit d'un compte authentifié sur une équipe et ses matchs, rôle compris, se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`, `TeamRoleIT`). Une session live n'est pilotée que par son créateur (`LiveSessionService`), tant qu'il a le droit de saisir pour l'équipe. `/players` et le rattachement d'un joueur à une équipe restent réservés au propriétaire.

## Ordre de traitement recommandé
1. Q1 (texte, avec l'accord de l'utilisateur).
2. ARCH-001, en dernier, sur le code final.

## Limites
Lecture seule : ni test ni build lancé par cette revue. `target/orch.log` affiche 502 tests, 0 échec.
