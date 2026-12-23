---
id: MV-006
titre: Partager une équipe avec d'autres comptes, saisie des matchs comprise
type: feature
statut: EN REVUE
priorite: moyenne
cree: 2026-12-23
maj: 2026-12-23
depend_de: []
branche: feat/MV-006-partager-equipe-entre-comptes
debat: docs/reviews/2026-12-23-MV-006-partager-equipe-entre-comptes
---

# MV-006 — Partager une équipe avec d'autres comptes, saisie des matchs comprise

## Demande initiale
> je veux partager une équipe entre plusieurs comptes

## Problème et valeur
Une équipe n'est visible que par le compte qui l'a créée (`Team.java:47-50`, `TeamRepository`). Une autre personne qui veut consulter ses matchs ou en saisir un doit utiliser le même compte ou tout ressaisir de son côté, avec des stats de saison séparées.

Avec le partage, le propriétaire garde la main sur son équipe et ajoute d'autres comptes par leur pseudo. Ces membres consultent l'équipe et saisissent ses matchs. Tous les matchs alimentent les mêmes stats de saison, et le propriétaire peut retirer un accès à tout moment.

## User story
En tant que propriétaire d'une équipe, je veux donner à d'autres comptes le droit de la consulter et de saisir ses matchs, afin de réunir le suivi de l'équipe au même endroit sans partager mon mot de passe.

## Critères d'acceptation

### Ajouter un membre
- [x] **CA-1** — Étant donné une équipe dont je suis propriétaire et le pseudo exact d'un autre compte, quand j'appelle `POST /api/v1/teams/{id}:addMember` avec `{ pseudo }`, alors je reçois 201 avec `{ userId, pseudo, joinedAt }` et ce compte a accès à l'équipe dès sa requête suivante. Les espaces en début et fin de pseudo sont ignorés, la casse compte.
- [x] **CA-2** — Pseudo absent ou vide : 400. Pseudo inconnu : 404. Mon propre pseudo ou un compte déjà membre : 409. Dans tous ces cas, la liste des membres est inchangée.
- [x] **CA-3** — Étant donné deux ajouts simultanés du même pseudo, alors il n'y a qu'une seule appartenance et aucune réponse 500.
- [x] **CA-4** — Au-delà de 10 appels par minute et par IP à `:addMember`, la réponse est 429 avec `Retry-After`. `GET /teams` et `GET /teams/{id}/members` ne sont pas limités.

### Consulter
- [x] **CA-5** — Étant donné un membre, quand il appelle `GET /teams`, alors la liste contient ses équipes et l'équipe partagée, sans doublon. Chaque équipe porte un champ `access` : `OWNER` ou `MEMBER`.
- [x] **CA-6** — Étant donné un membre, quand il appelle `GET /teams/{id}`, `GET /teams/{id}/matches`, `GET /matches/{matchId}/live-stats` ou `GET /matches/{matchId}/live-stats/analysis` pour l'équipe partagée, alors il reçoit 200 avec les mêmes données que le propriétaire (hors `access`), matchs antérieurs à son ajout compris.
- [x] **CA-7** — Étant donné un membre et un joueur actuellement dans l'équipe partagée, quand il demande les stats de saison de ce joueur pour cette équipe, alors il reçoit les mêmes valeurs que le propriétaire.

### Saisir un match
- [x] **CA-8** — Étant donné un membre, quand il enregistre un match de l'équipe partagée (`POST /matches/{matchId}/live-stats`), alors il reçoit 201. Le propriétaire et tous les membres voient le match, et il compte dans les stats de saison.
- [x] **CA-9** — Étant donné un match enregistré après la mise en service, quand on lit `GET /teams/{id}/matches`, alors `recordedBy` contient le pseudo du compte qui l'a saisi. Il vaut `null` pour les matchs antérieurs.
- [x] **CA-10** — Étant donné un membre, quand il crée une session live pour l'équipe partagée, alors il reçoit 201 et peut envoyer les snapshots, changer `showPlayerNames`, la terminer et la rattacher au match final.
- [x] **CA-11** — Une session live reste pilotée par le compte qui l'a créée : le propriétaire de l'équipe ou un autre membre qui tente de la modifier reçoit 403, comme aujourd'hui.

### Corriger un doublon
- [x] **CA-12** — Étant donné le propriétaire de l'équipe, quand il appelle `DELETE /api/v1/matches/{matchId}`, alors il reçoit 200. Le match et ses events sont supprimés, ses lectures renvoient 404 et les stats de saison ne le comptent plus.
- [x] **CA-13** — La même suppression renvoie 403 à un membre, même s'il a saisi le match, et 404 à un tiers ou pour un match inexistant. Rien n'est supprimé.

### Gérer et retirer les accès
- [x] **CA-14** — Étant donné le propriétaire, quand il appelle `GET /teams/{id}/members`, alors il reçoit pour chaque membre `userId`, `pseudo` et `joinedAt`, sans email.
- [x] **CA-15** — Quand le propriétaire appelle `DELETE /teams/{id}/members/{userId}`, ou quand un membre appelle `DELETE /teams/{id}/members/me`, alors 200. Un membre qui vise un autre membre reçoit 403. Un `userId` non membre, demandé par le propriétaire, donne 404. `members/me` ne demande aucun identifiant de compte ; appelé par le propriétaire, il donne 409, et 404 à un tiers.
- [x] **CA-16** — Étant donné un membre retiré ou parti, alors dès la requête suivante l'équipe n'est plus dans son `GET /teams`, les lectures de CA-6 et CA-7 lui renvoient 404, y compris pour les matchs qu'il a saisis, et tout nouvel enregistrement de match pour l'équipe renvoie 404.
- [x] **CA-17** — Étant donné un membre retiré ou parti, alors les matchs qu'il a saisis restent dans l'équipe, avec les mêmes stats de saison et le même `recordedBy`.
- [x] **CA-18** — Étant donné une session live en cours créée par ce membre pour l'équipe, quand il est retiré ou part, alors elle passe en `ENDED` dans la même opération, et ses appels suivants (snapshot, `PATCH`, `:end`) reçoivent 403. Ses sessions pour d'autres équipes ne changent pas. Les noms des joueurs ne sont plus affichés sur la page publique de ces sessions, en cours ou déjà terminées ; le score reste visible jusqu'à leur expiration.

### Rester isolé
- [x] **CA-19** — Étant donné un membre, quand il appelle `:assignPlayers`, `:removePlayers`, `:addMember` ou `GET /teams/{id}/members` sur l'équipe partagée, alors il reçoit 403 et rien n'est modifié.
- [x] **CA-20** — Étant donné un membre, alors `GET /players` ne renvoie que ses propres joueurs. `GET`, `PUT` et `DELETE /players/{id}` sur un joueur du propriétaire renvoient 404, comme la création ou la modification d'un de ses joueurs avec l'équipe partagée dans `teamIds`.
- [x] **CA-21** — Étant donné un membre de l'équipe A, alors les autres équipes du propriétaire, leurs matchs et leurs stats de saison lui renvoient 404, même si un joueur appartient aux deux équipes.
- [x] **CA-22** — Étant donné un compte ni propriétaire ni membre, alors les codes de réponse actuels sont inchangés (`DataIsolationIT` reste vert), et les nouveaux endpoints lui renvoient 404.

### Contrat
- [x] **CA-23** — Un nouveau document `team-sharing-api-doc.md` à la racine décrit les endpoints, `access`, `recordedBy` et les codes d'erreur. `live-overlay-api-doc.md` et `live-stats-api-contract.md` précisent qu'un membre peut saisir un match, et ce que devient sa session s'il est retiré.

## Règles métier
- Une équipe garde un seul propriétaire. Le partage ne transfère rien et ne copie rien.
- Un match appartient à l'équipe, donc à son propriétaire, quel que soit le compte qui le saisit (Q4). `matches.user_id` garde donc son sens, et l'auteur de la saisie est enregistré à part.
- Un match enregistré ne se modifie pas et ne se remplace pas : un `matchId` déjà pris renvoie 409, comme aujourd'hui (`LiveStatsService.java:43-45`).
- L'accès vient uniquement d'une appartenance enregistrée. Connaître un identifiant ne donne aucun droit.
- Un membre sait que l'équipe existe : une action refusée répond 403. Pour les autres comptes, la réponse ne change pas.
- Aucune règle de score, de set ou de rotation n'est touchée.

## Hors périmètre
- Modification de l'effectif ou de l'équipe par un membre : décision Q1.
- Détection ou fusion automatique des doublons : une équipe peut jouer plusieurs matchs le même jour en tournoi, et refuser un enregistrement final ferait risquer la perte de la saisie.
- Saisie d'un même match à plusieurs en temps réel, ou reprise d'une session live par un autre compte.
- Acceptation par la personne ajoutée, notification et invitation par email : l'accès est immédiat (Q2) et l'application n'a pas d'envoi d'email en service.
- Recherche ou autocomplétion de pseudos : seul le pseudo exact est accepté.
- Transfert de propriété, clubs ou organisations, rôles personnalisés.
- Écrans du front : projet séparé, à planifier à partir de `team-sharing-api-doc.md`.

## Impacts
- **API / contrat front** : 4 nouveaux endpoints (`:addMember`, liste des membres, retrait ou départ, suppression d'un match). `TeamDto` gagne `access` et `MatchDto` gagne `recordedBy` (ajouts rétrocompatibles). Le front doit :
  - demander une confirmation avant l'ajout en réaffichant le pseudo saisi ;
  - masquer l'édition de l'effectif sur une équipe partagée ;
  - lire l'effectif d'une équipe partagée dans `TeamDto.players`, pas dans `GET /players`.
- **Données** : une migration `V12` ajoute les appartenances (une seule par équipe et par compte) et l'auteur de la saisie sur `matches`, nullable. Aucune ligne existante modifiée. Les tests n'exécutent pas Flyway : SQL à relire et à essayer sur la base de dev.
- **Public / overlay** : format et charge inchangés. Un membre peut lancer une diffusion publique de l'équipe et y afficher les noms des joueurs.
- **Vie privée** : le partage donne accès aux noms et aux performances des joueurs, parfois mineurs. D'où la liste des membres et le retrait immédiat.
- **Autres** : la règle multi-tenant de `CLAUDE.md` et `DataIsolationIT` sont à compléter avec l'exception du partage. `RateLimitFilter` reçoit une règle pour `:addMember`, sans modifier `application*.properties`. Le calcul de `access` et de `recordedBy` ne doit pas ajouter une requête par équipe ou par match.

## Hypothèses
- Le membre voit tout l'historique de l'équipe, pas seulement les matchs postérieurs à son ajout.
- Un membre peut choisir d'afficher les noms des joueurs sur l'overlay de ses sessions.
- Le propriétaire et les membres voient le pseudo de l'auteur de chaque match. Seul le propriétaire voit la liste des membres.
- Un membre peut quitter l'équipe lui-même.
- Pas de limite au nombre de membres.
- La confirmation contre la faute de frappe est faite par le front : le serveur n'aurait que le pseudo saisi à réafficher.

## Décisions
| Question | Décision | Par | Date |
|---|---|---|---|
| Q1 — Droits des autres comptes | B : consulter et saisir des matchs, sessions live comprises | Utilisateur | 2026-12-23 |
| Q2 — Façon de rejoindre l'équipe | B : ajout par le pseudo, accès immédiat | Utilisateur | 2026-12-23 |
| Q3 — Même match saisi par deux comptes | A : le propriétaire peut supprimer un match, le pseudo de l'auteur est affiché (CA-9, CA-12, CA-13) | Utilisateur | 2026-12-23 |
| Q4 — Propriété d'un match saisi par un membre | À l'équipe : il y reste après le départ du membre, qui ne le voit plus (CA-16, CA-17) | Utilisateur | 2026-12-23 |
| Q5 — Retrait d'un membre pendant une saisie | Arrêt immédiat : session live terminée, enregistrement final refusé, saisie en cours perdue (CA-16, CA-18) | Utilisateur | 2026-12-23 |
| Q6 — Page publique d'une session après le retrait ou le départ de son auteur | Noms des joueurs masqués, score visible jusqu'à l'expiration (CA-18) | Utilisateur | 2026-12-23 |
| Q7 — Départ d'un membre depuis l'application | Route dédiée `DELETE /teams/{id}/members/me` (CA-15) | Utilisateur | 2026-12-23 |
| Q8 — Règle multi-tenant de `CLAUDE.md` | Complétée avec l'exception du partage | Utilisateur | 2026-12-23 |

## Risques
- Fuite de données par un accès oublié ou trop large — mitigation : règle d'accès à l'équipe définie à un seul endroit, un test d'intégration par endpoint pour propriétaire, membre, membre retiré et tiers.
- Accès donné au mauvais compte par faute de frappe — mitigation : pseudo exact, confirmation côté front, membres visibles et retirables.
- L'ajout révèle si un pseudo existe, ce qui est inhérent au choix Q2 — mitigation : pseudo exact uniquement, aucune autre information renvoyée, limite de débit (CA-4).
- Stats de saison faussées par un doublon jusqu'à sa suppression — mitigation : `recordedBy` aide à le repérer, le propriétaire le supprime.
- Suppression d'un match par erreur, sans retour possible — mitigation : réservée au propriétaire, confirmation côté front.
- Saisie perdue si un membre est retiré pendant un match, conséquence acceptée (Q5) — mitigation : comportement documenté pour le front (CA-23), qui peut avertir avant le retrait.
- Fonction inutilisable tant que le front n'est pas prêt — mitigation : contrat documenté et livraison coordonnée.

## Historique
| Date | Statut | Événement |
|---|---|---|
| 2026-12-23 | BROUILLON | Création depuis la demande utilisateur |
| 2026-12-23 | BROUILLON | Q1 (consulter et saisir) et Q2 (par le pseudo) intégrées ; Q3 (doublons) ouverte |
| 2026-12-23 | PRÊT | Q3 (suppression par le propriétaire), Q4 (match à l'équipe) et Q5 (arrêt immédiat) tranchées par l'utilisateur |
| 2026-12-23 | EN COURS | Développement lancé (validation utilisateur) |
| 2026-12-23 | EN REVUE | Implémentation terminée, 443 tests verts ; revue critic, perf, architect |
| 2026-12-23 | EN REVUE | Round 1 : 0 bloquant, 2 majeurs ; Q6 à Q8 tranchées par l'utilisateur, CA-15 et CA-18 précisés |
| 2026-12-23 | EN REVUE | Débat terminé : PRÊT, 2 rounds, voir docs/reviews/2026-12-23-MV-006-partager-equipe-entre-comptes |
