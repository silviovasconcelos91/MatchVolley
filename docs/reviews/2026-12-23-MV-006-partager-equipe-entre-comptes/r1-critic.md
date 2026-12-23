---
type: critic-review
round: 1
bloquants: 0
majeurs: 2
mineurs: 1
---
# Revue critique — MV-006, partager une équipe entre comptes

Base : `416120f`, fichiers non suivis compris. Lecture du code et des tests uniquement : aucun test relancé par moi (443 verts dans `target/orch.log`). Le build natif n'est pas couvert par cette revue.

Aucun accès trop large trouvé sur les endpoints authentifiés. Les deux MAJEURS portent sur ce qui reste après un retrait et sur un départ impossible en pratique.

### CRIT-001 — Après un retrait, les noms des joueurs restent publics jusqu'à 24 h et plus personne ne peut les masquer [MAJEUR]
- **Localisation** : `service/LiveSessionService.java:135-148` (`endSessionsOf`, `markEnded`), `:169` (`isDriver`) ; `service/LivePublicViewService.java` (`toView`)
- **Constat** : le retrait passe la session en `ENDED` et fixe son expiration à maintenant + 24 h, sans toucher à `showPlayerNames`. La vue publique d'une session `ENDED` affiche encore le dernier snapshot, noms compris si l'option est active. Avant MV-006, le créateur pouvait toujours masquer les noms après la fin (`live-overlay-api-doc.md` : `PATCH` « Autorisé aussi après `ENDED` »). Après un retrait, ce recours disparaît : 403 pour l'ancien membre (CA-18) et 403 pour le propriétaire (CA-11).
- **Scénario de défaillance** : un membre diffuse un match de l'équipe avec `showPlayerNames = true`, puis le propriétaire le retire. Obtenu : l'overlay public montre encore des noms de joueurs pendant 24 h, sans action possible du propriétaire. Attendu : le retrait coupe aussi cette exposition, ou le propriétaire peut le faire. Même blocage pour une session du membre terminée juste avant son retrait : `findLiveForUpdate` ne prend que les sessions `LIVE`.
- **Preuve** : lecture du code. `markEnded` n'écrit que `status`, `endedAt`, `updatedAt` et `expiresAt` ; `toView` transmet `isShowPlayerNames()` sans regarder le statut. `should_end_only_sessions_of_this_team_when_member_is_removed_or_leaves` ne vérifie que le statut public. Test à écrire : session avec noms affichés et un point marqué, retrait, puis lecture publique ; `topScorers[].name` doit être `null`.
- **Correction proposée** : au retrait, mettre `showPlayerNames` à `false` sur toutes les sessions non expirées du membre pour cette équipe, `ENDED` comprises, en plus de terminer celles qui sont `LIVE`. L'ETag change déjà avec ce champ. Documenter l'effet.
- **Nuance** : le code respecte la lettre de CA-11 et CA-18 ; c'est le ticket qui n'a pas vu ce cas. Il justifie pourtant le « retrait immédiat » par la vie privée de joueurs parfois mineurs. Un arbitrage de l'utilisateur est légitime.
- **Question au développeur** : qui peut retirer ces noms de l'overlay pendant les 24 h qui suivent le retrait ?

### CRIT-002 — Un membre connecté normalement ne peut pas quitter l'équipe (CA-15) [MAJEUR]
- **Localisation** : `controller/TeamController.java:90` ; `src/test/java/vasconcelos/volleymatch/TeamSharingITSupport.java:57`
- **Constat** : le départ exige le `userId` du membre, or seule la réponse de `POST /auth:register` le renvoie. `AuthResponse` ne contient que les deux jetons, le JWT porte l'email, et la liste des membres répond 403 à un membre.
- **Scénario de défaillance** : un compte déjà inscrit est ajouté à une équipe, sans acceptation de sa part (Q2), se connecte et veut partir. Il ne dispose d'aucune valeur à mettre dans l'URL. Obtenu : départ impossible sans le propriétaire. Attendu : CA-15, « quand un membre l'appelle pour lui-même, alors 200 ».
- **Preuve** : `UserResponse` et `TeamMemberDto` sont les seuls DTOs qui exposent l'identifiant d'un compte. Les tests de départ passent parce que `account(...)` conserve l'identifiant reçu à l'inscription, ce qu'un client reconnecté n'a pas. Le développeur signale lui-même le manque et le documente ; cela ne rend pas le critère utilisable.
- **Correction proposée** : accepter `DELETE /teams/{id}/members/me`, ou renvoyer l'identifiant du compte à la connexion. La première option reste dans le périmètre du ticket. Ajouter un test de départ qui n'utilise que le jeton obtenu par `auth:login`.
- **Question au développeur** : par quel appel un compte inscrit avant cette version obtient-il son `userId` ?

### CRIT-003 — Un pseudo enregistré avec un espace au début ou à la fin ne peut pas être ajouté [MINEUR]
- **Localisation** : `service/TeamMemberService.java:48` ; `service/AuthService.java` (`register`, `validateRegistration`)
- **Constat** : l'inscription garde les espaces du pseudo, `:addMember` les retire avant une recherche exacte.
- **Scénario de défaillance** : un compte s'inscrit avec `"coach "`, par exemple via une saisie automatique. Le propriétaire saisit `"coach"` ou `"coach "` : 404 dans les deux cas, sans contournement, car aucune route ne renomme un compte. Si un autre compte `"coach"` existe, c'est lui qui reçoit l'accès.
- **Preuve** : `register` enregistre `request.pseudo()` tel quel ; `addMember` cherche `strip()`. Le développeur le signale. Gravité MINEUR faute de savoir si le front retire déjà ces espaces ou si de tels comptes existent.
- **Correction proposée** : retirer les espaces à l'inscription pour les nouveaux comptes, et vérifier en base s'il en existe d'anciens.
- **Question au développeur** : le front retire-t-il les espaces à l'inscription ?

## Position sur les trois lectures
| CA | Position | Raison |
|---|---|---|
| CA-7 | Acceptée | Le critère vise « un joueur actuellement dans l'équipe partagée ». Le 404 pour tout autre joueur, même celui du membre, est la lecture la plus stricte et ne révèle rien. |
| CA-16 | Acceptée | Le critère parle d'« enregistrement de match ». Un ancien membre redevient un tiers, et CA-22 impose de garder le 403 historique à la création d'une session live. |
| CA-18 | Acceptée | Le 403 découle de la perte d'accès. Après un nouvel ajout, l'accès est rétabli et le 409 (« session terminée ») est le code normal. La session ne repasse pas en `LIVE`. |

## Vérifié sans constat
- **Accès par endpoint** (propriétaire, membre, ancien membre, tiers) : équipes, matchs, live-stats, analyse, stats de saison, sessions live, membres, effectif, suppression, joueurs. L'auteur d'un match n'en tire aucun droit ; un match ancien d'un autre compte rattaché à l'équipe n'est pas partagé.
- **Retrait contre saisie** : le verrou partagé sur l'appartenance et le verrou exclusif du retrait couvrent les deux ordres. L'ordre appartenance puis session est constant ; snapshot, `PATCH` et `:end` lisent l'appartenance sans la verrouiller. Je n'ai pas trouvé d'interblocage.
- **Tests de concurrence** : ils attendent que PostgreSQL signale la requête bloquée avant de valider ; ils prouvent bien l'entrelacement annoncé.
- **V12** : types, nullabilité, contrainte unique et clés étrangères concordent avec `TeamMember` et `Match`. `live_sessions.match_id` n'a pas de clé étrangère : la suppression d'un match lié ne peut pas échouer pour cette raison.
- **CA-4** : la règle est propre à `:addMember`, avec un compteur séparé et un défaut à 10.

Reste ouvert hors code : la règle multi-tenant de `CLAUDE.md`, que le ticket prévoit de compléter, attend l'accord de l'utilisateur.
