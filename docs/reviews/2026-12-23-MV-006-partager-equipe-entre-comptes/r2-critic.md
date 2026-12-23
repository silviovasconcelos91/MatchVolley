---
type: critic-review
round: 2
valides: 3
insuffisants: 0
maintenus: 0
nouveaux_bloquants: 0
nouveaux_majeurs: 0
nouveaux_mineurs: 1
---
# Revue critique, round 2 — MV-006

Lecture du code et des tests uniquement, aucun test relancé par moi (464 verts dans les journaux de `target/`). Build natif de l'état final non couvert.

| ID | Verdict | Justification |
|---|---|---|
| CRIT-001 | VALIDÉ | `revokeSessionsOf` masque les noms sur toutes les sessions non expirées du membre pour l'équipe, `ENDED` comprises, sans prolonger celles déjà terminées. Le test cherche le nom dans tout le corps public, avant et après, pour le retrait et le départ. |
| CRIT-002 | VALIDÉ | `DELETE /teams/{id}/members/me` répond au choix de l'utilisateur (Q7). Le test part du seul jeton de `auth:login`. 409 pour le propriétaire et 404 pour un tiers sont testés. |
| CRIT-003 | VALIDÉ | Espaces retirés avant la validation et le contrôle d'unicité à l'inscription. L'ordre de recherche du développeur est meilleur que l'inverse : il respecte CA-1 et évite qu'une espace ajoutée par un clavier désigne un autre compte. Reste signalé ci-dessous. |

## Points examinés
- **Masquage contre snapshot ou `PATCH`** : tous verrouillent la ligne de la session. Si le membre passe d'abord, le retrait attend, relit la ligne validée, puis termine et masque. Si le retrait passe d'abord, l'appel du membre reçoit 403. Une session en cours de création est couverte par le verrou sur l'appartenance.
- **Interblocage** : l'ordre reste appartenance puis sessions. Verrouiller aussi les sessions `ENDED` n'ajoute pas d'ordre inverse.
- **ETag** : il contient `showPlayerNames`, donc il change aussi pour une session déjà `ENDED`. Les réponses sont en `no-cache` : un overlay ouvert retire les noms au prochain appel.
- **`members/me`** : la route littérale l'emporte sur `{userId}`, et `me` n'est pas un UUID. Même chemin de retrait (`endMembership`) que pour le propriétaire.
- **Nouvel ajout** : le membre peut réafficher les noms par `PATCH`. C'est normal, puisqu'il a de nouveau accès ; c'est documenté.
- **Règles déplacées dans `TeamAccessService`** (`canReadPlayerStats`, `requireCanRemoveMember`) : droits identiques à ceux du round 1.
- **`CLAUDE.md`** : l'exception décrite correspond au code.

## Reste de CRIT-003, non bloquant
Un ancien compte `"coach "` n'empêche pas une nouvelle inscription sous `"coach"`, car l'unicité compare le texte exact. Le propriétaire qui saisit `"coach "` ajoute alors le nouveau compte. Il faut un ancien pseudo avec espaces pour que ce cas existe. Compter ces comptes en production avant la livraison suffit à trancher : s'il n'y en a aucun, le sujet est clos.

## Nouveau constat

### CRIT-101 — Le masquage n'est pas vérifié quand un `PATCH` précède de peu le retrait [MINEUR]
- **Localisation** : `src/test/java/vasconcelos/volleymatch/TeamSharingConcurrencyIT.java`, `should_end_session_and_keep_last_snapshot_when_member_is_removed_while_sending_it`
- **Constat** : ce test active les noms dans la transaction du membre, puis le retire. Il vérifie le statut et la révision, pas `show_player_names`.
- **Scénario** : une régression qui réécrirait la valeur `true` du `PATCH` après le retrait laisserait ce test vert. Le code actuel est correct à la lecture ; seule la preuve manque.
- **Correction proposée** : vérifier dans ce test que `show_player_names` vaut `false` après le retrait.
- **Question au développeur** : aucune.
