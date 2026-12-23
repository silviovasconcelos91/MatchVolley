---
type: critic-review
round: 1
bloquants: 0
majeurs: 0
mineurs: 1
---
# Revue critique — MV-007, rôle de chaque membre d'une équipe

Base : `a6841ef`, fichiers non suivis compris. Lecture du code et des tests uniquement : aucun test relancé par moi (502 verts dans `target/orch.log`). Build natif non couvert.

Aucune écriture restée ouverte à un `VIEWER`, aucun CA non couvert ou mal interprété.

### CRIT-001 — L'enregistrement avec `liveSessionId` n'a pas de test de concurrence [MINEUR]
- **Localisation** : `src/test/java/vasconcelos/volleymatch/TeamSharingConcurrencyIT.java`, `should_keep_match_when_member_becomes_viewer_while_match_is_being_saved` et `should_return403_and_save_nothing_when_member_is_becoming_viewer_while_saving_match`
- **Constat** : ces deux tests enregistrent un match avec `liveSessionId` à `null`. Or l'enregistrement qui cite une session est la seule saisie qui verrouille à la fois l'adhésion et une session existante. C'est aussi l'envoi final habituel d'un match diffusé en direct.
- **Scénario** : si une évolution rattachait la session avant de contrôler le droit de saisir, l'ordre des verrous s'inverserait par rapport au changement de rôle. Un interblocage deviendrait possible, donc un 500, interdit par CA-15. Aucun test ne le verrait. Le code actuel est correct : `saveLiveStats` verrouille l'adhésion, puis la session, comme `changeRole`.
- **Preuve** : lecture. `TeamRoleIT` couvre `liveSessionId` après un changement de rôle, mais sans simultanéité.
- **Correction proposée** : dans les deux tests, démarrer une session et passer son identifiant. Vérifier dans le premier cas que le match est conservé et la session `ENDED` et liée au match ; dans le second, 403, aucun match et une session `ENDED` sans `matchId`.
- **Question au développeur** : aucune.

## Position sur les lectures
| CA | Position | Raison |
|---|---|---|
| CA-2 | Acceptée | Une valeur de casse différente ou une chaîne vide est un rôle inconnu. Prendre `""` pour une absence donnerait un rôle sans que le client l'ait demandé. Le vocabulaire reste aussi strict que les autres enums de l'API. |
| CA-4 | Acceptée | Le propriétaire n'est pas dans `team_members` ; le critère prévoit 404 si `userId` n'est pas membre. Son accès ne peut pas être modifié par cette route. |
| CA-14 | Acceptée | Le compte a de nouveau le droit de saisir, donc de piloter ses sessions. Les noms restent masqués tant qu'il ne les réaffiche pas lui-même. Même règle que MV-006, documentée. |

## Vérifié sans constat
- **Écritures d'un `VIEWER`** : enregistrement, création de session, snapshot, `PATCH`, `:end`, rattachement par `liveSessionId`, effectif, membres, rôles, suppression de match, joueurs. Citer une ancienne session de l'équipe en enregistrant pour sa propre équipe ne la modifie pas.
- **Perte de droit pendant une saisie** : sessions en cours terminées et noms masqués dans la même transaction que le rôle, par la même méthode que le retrait.
- **Concurrence** : le rôle est lu sur la ligne verrouillée à l'enregistrement et à la création. Pour snapshot, `PATCH` et `:end`, il est lu après le verrou de la session. Changement contre retrait, et deux changements, passent l'un après l'autre. Ordre adhésion puis sessions constant ; je n'ai pas trouvé d'interblocage.
- **Tests de concurrence jamais vus rouges** : ils restent probants. Chacun échoue si la seconde opération n'attend pas la première, puis vérifie l'état final. Celui des deux changements échouerait aussi avec un rôle lu avant le verrou.
- **V13** : les lignes existantes deviennent `RECORDER`, la valeur par défaut est retirée ensuite, la contrainte correspond à `TeamRole`, le type à l'entité.
- **Tests MV-006** : non affaiblis. Le helper demande `RECORDER`, soit les droits d'un ancien membre ; seules changent les valeurs de `access` et la présence de `role`.
- **`GET /teams`** : pas de doublon possible, puisque le propriétaire ne peut pas être ajouté comme membre et que l'adhésion est unique.
- **Documents** : tableau des droits, codes et effets conformes au code. La mention « saisie perdue » est nuancée comme demandé par CA-17.
