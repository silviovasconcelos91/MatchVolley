---
id: MV-007
titre: Attribuer un rôle à chaque membre d'une équipe, dont un rôle de consultation seule
type: feature
statut: EN REVUE
priorite: moyenne
cree: 2026-12-23
maj: 2026-12-23
depend_de: [MV-006]
branche: feat/MV-007-attribuer-role-membre-equipe
debat: docs/reviews/2026-12-23-MV-007-attribuer-role-membre-equipe
---

# MV-007 — Attribuer un rôle à chaque membre d'une équipe, dont un rôle de consultation seule

## Demande initiale
> J'aimerai pouvoir assigné des rôles, que les comptes puissent par exemple uniquement consultés les stats de matchs.

## Problème et valeur
Avec MV-006, tous les membres ont les mêmes droits : consulter l'équipe et saisir ses matchs (`TeamAccess.java`). Le propriétaire ne peut donc pas donner accès aux stats sans autoriser aussi l'enregistrement de matchs, qui comptent dans la saison, et le lancement d'une diffusion publique.

Avec un rôle par membre, il choisit qui saisit et qui consulte seulement, et peut changer d'avis sans retirer le membre.

## User story
En tant que propriétaire d'une équipe, je veux choisir le rôle de chaque membre, afin que certains comptes consultent les stats sans pouvoir saisir de match.

## Critères d'acceptation

### Attribuer un rôle
- [x] **CA-1** — Étant donné une équipe dont je suis propriétaire, quand j'appelle `POST /teams/{id}:addMember` avec `{ pseudo, role }`, `role` valant `RECORDER` ou `VIEWER`, alors je reçois 201 et le membre porte ce rôle. Sans `role`, ou avec `null`, le membre est `VIEWER`.
- [x] **CA-2** — Étant donné un `role` inconnu ou `OWNER`, à l'ajout ou au changement, alors la réponse est 400 dans l'enveloppe `ApiResponse` et rien n'est modifié.
- [x] **CA-3** — Étant donné un membre, quand le propriétaire appelle `PATCH /teams/{id}/members/{userId}` avec `{ role }`, alors il reçoit 200 avec le membre à jour, et les nouveaux droits valent dès la requête suivante du membre. `joinedAt` ne change pas. Redonner le même rôle renvoie 200 sans autre effet. `role` absent : 400.
- [x] **CA-4** — Le même `PATCH` renvoie 403 à un membre, y compris pour son propre rôle, et 404 à un tiers ou si `userId` n'est pas membre. Rien n'est modifié.

### Afficher le rôle
- [x] **CA-5** — `TeamDto.access` vaut `OWNER`, `RECORDER` ou `VIEWER` selon le compte connecté, dans toutes les réponses contenant une équipe. La valeur `MEMBER` n'existe plus.
- [x] **CA-6** — Chaque membre renvoyé par `GET /teams/{id}/members`, `:addMember` et le `PATCH` porte `role`.

### Consulter seulement
- [x] **CA-7** — Étant donné un `VIEWER`, quand il lit l'équipe, ses matchs, leurs stats, leur analyse et les stats de saison d'un joueur de l'équipe, alors il reçoit 200 avec les mêmes données que le propriétaire (hors `access`).
- [x] **CA-8** — Étant donné un `VIEWER`, quand il enregistre un match (`POST /matches/{matchId}/live-stats`) ou crée une session live pour l'équipe, alors il reçoit 403 et rien n'est créé.
- [x] **CA-9** — Étant donné un `VIEWER`, alors la gestion de l'effectif et des membres et la suppression d'un match lui renvoient 403. Il peut quitter l'équipe (`members/me`).
- [x] **CA-10** — Étant donné un `RECORDER`, alors ses droits sont ceux d'un membre de MV-006 : les tests de saisie, de session live et d'isolation de MV-006 restent verts avec ce rôle.

### Changer de rôle pendant une saisie
- [x] **CA-11** — Étant donné un `RECORDER` avec une session live en cours pour l'équipe, quand il passe `VIEWER`, alors la session passe en `ENDED` dans la même opération. Ses appels suivants (snapshot, `PATCH`, `:end`) et l'enregistrement final du match reçoivent 403. Ses sessions pour d'autres équipes ne changent pas.
- [x] **CA-12** — Dans le même cas, les noms des joueurs sont masqués sur la page publique de ses sessions non expirées pour l'équipe, en cours ou terminées. Le score reste visible jusqu'à leur expiration.
- [x] **CA-13** — Les matchs déjà enregistrés par ce membre restent dans l'équipe, avec le même `recordedBy`, et il peut toujours les lire.
- [x] **CA-14** — Étant donné un `VIEWER` qui redevient `RECORDER`, alors il peut créer une session et enregistrer un match. Ses sessions terminées le restent, et un match commencé avant le changement s'enregistre (201) même s'il cite une de ces sessions dans `liveSessionId`.
- [x] **CA-15** — Étant donné un passage en `VIEWER` simultané à un enregistrement de match ou à une création de session, alors soit l'opération est validée avant le changement (match conservé, session terminée), soit elle est refusée en 403. Aucune session ne reste en cours, aucune réponse 500.

### Isolation et contrat
- [x] **CA-16** — Le rôle vaut pour une seule équipe : un compte `RECORDER` de A et `VIEWER` de B ne peut pas saisir pour B. Pour un compte ni propriétaire ni membre, les codes de réponse sont inchangés (`DataIsolationIT` reste vert).
- [x] **CA-17** — `team-sharing-api-doc.md` décrit les rôles, le tableau des droits par rôle, le `PATCH` et l'effet d'un changement pendant une saisie. `live-overlay-api-doc.md` et `live-stats-api-contract.md` indiquent les nouveaux 403. La mention « saisie perdue » de MV-006 est nuancée dans ces documents : l'enregistrement est refusé tant que le compte n'a pas le droit de saisir, et accepté si ce droit lui est rendu et que le front a conservé la saisie.

## Règles métier
| Action | `OWNER` | `RECORDER` | `VIEWER` |
|---|---|---|---|
| Consulter l'équipe, les matchs, les analyses, les stats de saison | oui | oui | oui |
| Enregistrer un match, mener ses sessions live | oui | oui | non |
| Gérer l'effectif, les membres et les rôles, supprimer un match | oui | non | non |

- Un membre a un seul rôle par équipe. `OWNER` n'est pas un rôle attribuable : le propriétaire reste unique.
- Un membre sait que l'équipe existe : une action refusée répond 403, jamais 404.
- Perdre le droit de saisir a le même effet sur les sessions live que perdre l'accès (décision Q4, dans la suite de Q5 et Q6 de MV-006).
- Aucune règle de score, de set ou de rotation n'est touchée.

## Hors périmètre
- Rôles supplémentaires, dont la gestion de l'effectif ou des accès par un membre : décision Q2.
- Rôles personnalisables, droits à la carte, rôle commun à toutes les équipes d'un compte.
- Transfert de propriété.
- Suppression d'une équipe : sujet distinct.
- Notification du membre quand son rôle change.
- Écrans du front : projet séparé.

## Impacts
- **API / contrat front** : un nouvel endpoint (`PATCH /teams/{id}/members/{userId}`), `role` dans l'ajout et la liste des membres. `access: MEMBER` est remplacé par `RECORDER` et `VIEWER`, ce qui n'est sans conséquence que tant qu'aucun front publié ne lit `MEMBER`. Le front doit masquer la saisie pour un `VIEWER` et prévenir avant de passer un membre en `VIEWER` pendant sa saisie.
- **Données** : une migration `V13` ajoute le rôle, obligatoire, sur `team_members`. Les membres déjà présents deviennent `RECORDER` et gardent leurs droits. `V12` n'est pas modifiée, conformément à `CLAUDE.md`, même si elle n'est pas encore déployée. Les tests n'exécutent pas Flyway : SQL à relire et à essayer.
- **Public / overlay** : format et charge inchangés. Un `VIEWER` ne peut pas lancer de diffusion.
- **Vie privée** : un `VIEWER` voit les noms et les performances des joueurs, parfois mineurs.
- **Autres** : `TeamAccessService` reste le seul endroit qui décide des droits. Aujourd'hui, `findTeamForRecording` et `canAccess` ne distinguent pas les membres, et l'absence de droit donne 404 à l'enregistrement : le cas `VIEWER` doit donner 403. Le calcul de `access` ne doit pas ajouter une requête par équipe. Règle multi-tenant de `CLAUDE.md` à préciser avec les rôles.

## Hypothèses
- Sans rôle précisé à l'ajout, le membre peut seulement consulter : le choix le moins risqué, modifiable ensuite.
- Un retour au rôle de saisie ne relance pas une session live terminée : il faut en créer une autre.
- Un membre voit son propre rôle, pas celui des autres.

## Décisions
| Question | Décision | Par | Date |
|---|---|---|---|
| Q1 — Ce que voit un compte en consultation | A : toute l'équipe en lecture seule (effectif, matchs, analyses, stats de saison) | Utilisateur | 2026-12-23 |
| Q2 — Rôles en plus du propriétaire | A : deux rôles, saisie (`RECORDER`) et consultation (`VIEWER`) | Utilisateur | 2026-12-23 |
| Q3 — Mise en production | A : partage (MV-006) et rôles livrés ensemble | Utilisateur | 2026-12-23 |
| Q4 — Passage en consultation pendant une saisie | Arrêt immédiat, comme un retrait : session live terminée, noms masqués, enregistrement final refusé (CA-11, CA-12) | Utilisateur | 2026-12-23 |

## Risques
- Un accès en écriture oublié pour `VIEWER` — mitigation : droits décidés à un seul endroit, un test d'intégration par action et par rôle.
- Saisie interrompue par un changement de rôle, conséquence acceptée (Q4) — mitigation : comportement documenté, avertissement côté front.
- Contrat `access` modifié après la publication du front — mitigation : livraison groupée (Q3).

## Historique
| Date | Statut | Événement |
|---|---|---|
| 2026-12-23 | BROUILLON | Création depuis la demande utilisateur |
| 2026-12-23 | PRÊT | Q1 à Q4 tranchées par l'utilisateur (recommandations retenues) |
| 2026-12-23 | EN COURS | Développement lancé (validation utilisateur) |
| 2026-12-23 | EN REVUE | Implémentation terminée, tests verts ; revue critic, perf, architect |
| 2026-12-23 | EN REVUE | Débat terminé : PRÊT, 1 round, voir docs/reviews/2026-12-23-MV-007-attribuer-role-membre-equipe |
