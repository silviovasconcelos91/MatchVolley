# Partage d'équipe — API Frontend

Le propriétaire d'une équipe peut la partager avec d'autres comptes. Un **membre** consulte l'équipe et saisit ses matchs, sessions live comprises. Seul le **propriétaire** gère l'effectif, les membres et la suppression des matchs.

Tous les endpoints exigent `Authorization: Bearer <access_token>`. Réponses et erreurs dans l'enveloppe habituelle `{ data, message, status }` (exception : le `401`, voir `auth-api-doc.md`).

---

## Droits

| Action | Propriétaire | Membre | Autre compte |
|---|---|---|---|
| Voir l'équipe, ses matchs, leurs stats et leur analyse | oui | oui | `404` |
| Stats de saison d'un joueur | ses joueurs | joueurs actuellement dans l'équipe, sinon `404` | `404` |
| Enregistrer un match (`POST /matches/{matchId}/live-stats`) | oui | oui | `404` |
| Créer une session live | oui | oui | `403` |
| Piloter une session live | la sienne | la sienne, tant qu'il est membre | `403` |
| `:assignPlayers`, `:removePlayers`, `:addMember`, liste des membres | oui | `403` | `404` |
| Retirer un membre | oui | `403` | `404` |
| Quitter l'équipe (`members/me`) | `409` | oui | `404` |
| Supprimer un match | oui | `403`, même s'il l'a saisi | `404` |
| `GET`, `PUT`, `DELETE /players/{id}` sur un joueur du propriétaire | oui | `404` | `404` |

Un membre sait que l'équipe existe : une action refusée répond `403`. Pour les autres comptes, l'équipe n'existe pas : `404`. Seule la création d'une session live garde son `403` historique.

---

## Champs ajoutés

### `access` sur `TeamDto`

Présent dans toutes les réponses qui contiennent une équipe (`GET /teams`, `GET /teams/{id}`, `POST /teams`, `:assignPlayers`, `:removePlayers`).

```json
{ "id": 42, "name": "Les Lynx", "city": "Lyon", "logoColor": "#000000", "players": [], "access": "MEMBER" }
```

| Valeur | Sens |
|---|---|
| `OWNER` | L'équipe appartient au compte connecté |
| `MEMBER` | L'équipe est partagée avec lui |

`GET /teams` renvoie les équipes du compte **et** celles partagées avec lui, sans doublon.

### `recordedBy` sur `MatchDto`

`GET /teams/{id}/matches` : pseudo du compte qui a enregistré le match, visible du propriétaire et des membres. `null` pour les matchs enregistrés avant cette fonction.

```json
{ "id": "1762369200000", "teamId": 42, "title": "Les Lynx vs Grenoble", "home": true, "date": "2026-11-05",
  "result": "won", "mySets": 3, "oppSets": 1, "recordedBy": "coach-lynx" }
```

---

## 1. Ajouter un membre

```
POST /api/v1/teams/{id}:addMember
Content-Type: application/json
```

```json
{ "pseudo": "coach-lynx" }
```

Pseudo **exact** : la casse compte, les espaces en début et fin sont ignorés (seule exception : un ancien compte dont le pseudo contient ces espaces n'est trouvé que saisi à l'identique, et si aucun compte ne porte le pseudo sans espaces ; le front ne doit donc pas les retirer lui-même). L'accès est immédiat, sans acceptation ni notification.

**Réponse `201`**

```json
{
  "data": {
    "userId": "3f0c6a8e-5b1d-4c47-9a57-0e3c2b7f1d22",
    "pseudo": "coach-lynx",
    "joinedAt": "2026-11-05T19:00:00.000Z"
  },
  "message": "Member added successfully",
  "status": 201
}
```

| Code | Cas |
|---|---|
| `400` | `pseudo` absent, vide ou de plus de 100 caractères |
| `403` | Le compte connecté est membre, pas propriétaire |
| `404` | Équipe inconnue ou non partagée avec le compte ; pseudo inconnu |
| `409` | Compte déjà membre, ou pseudo du propriétaire |
| `429` | Plus de 10 appels par minute et par IP ; attendre `Retry-After` secondes |

## 2. Lister les membres

```
GET /api/v1/teams/{id}/members
```

**Réponse `200`** : liste d'objets `{ userId, pseudo, joinedAt }`, du plus ancien au plus récent. Le propriétaire n'y figure pas. L'email n'est jamais renvoyé. `403` pour un membre, `404` pour les autres comptes.

## 3. Retirer un membre

```
DELETE /api/v1/teams/{id}/members/{userId}
```

Pour le propriétaire : `userId` vient de la liste des membres. Un membre qui y met son propre `userId` quitte l'équipe, mais la route `members/me` ci-dessous est faite pour cela.

| Code | Cas |
|---|---|
| `200` | Accès retiré (`data` : `null`) |
| `400` | `userId` n'est pas un UUID |
| `403` | Un membre vise un autre compte que le sien |
| `404` | `userId` n'est pas membre ; équipe inconnue ou non partagée avec le compte |

## 4. Quitter une équipe

```
DELETE /api/v1/teams/{id}/members/me
```

Pour un membre. Sans corps ni identifiant de compte : le token suffit.

| Code | Cas |
|---|---|
| `200` | Équipe quittée (`data` : `null`) |
| `404` | Équipe inconnue ou non partagée avec le compte, ou déjà quittée |
| `409` | Le compte est propriétaire de l'équipe |

## Effets d'un retrait ou d'un départ

Immédiats, et identiques dans les deux cas :

- l'équipe disparaît de son `GET /teams`, et toutes les lectures liées à l'équipe lui renvoient `404`, y compris pour les matchs qu'il a saisis ;
- **sa session live en cours pour cette équipe passe en `ENDED`** : ses appels suivants (snapshot, `PATCH`, `:end`) reçoivent `403`. Ses sessions pour d'autres équipes continuent ;
- **les noms des joueurs disparaissent de la page publique** de ses sessions pour cette équipe, en cours ou déjà terminées. Le score reste visible jusqu'à leur expiration (24 h après la fin) ;
- son enregistrement final est refusé (`404`) : **la saisie en cours est perdue** ;
- les matchs qu'il a déjà enregistrés restent dans l'équipe, avec le même `recordedBy` et les mêmes stats de saison.

S'il est ajouté de nouveau, il retrouve l'accès, mais sa session reste terminée, noms masqués sauf s'il les réaffiche (`PATCH`) : ses snapshots reçoivent `409`, il doit en créer une autre.

## 5. Supprimer un match

```
DELETE /api/v1/matches/{matchId}
```

Pour corriger un match enregistré deux fois. Réservé au propriétaire. Le match et ses events sont supprimés **définitivement**, et les stats de saison ne le comptent plus.

| Code | Cas |
|---|---|
| `200` | Supprimé (`data` : `null`) |
| `403` | Le compte connecté est membre, même s'il a saisi le match |
| `404` | Match inconnu, déjà supprimé, ou d'une équipe non partagée avec le compte |

---

## À prévoir côté front

- **Ajout** : demander une confirmation en réaffichant le pseudo saisi, car l'accès est immédiat.
- **Retrait et départ** : prévenir qu'une saisie en cours par ce membre sera arrêtée et perdue.
- **Suppression d'un match** : demander une confirmation, elle est définitive.
- **`access: "MEMBER"`** : masquer l'édition de l'effectif, la gestion des membres et la suppression des matchs.
- **Effectif d'une équipe partagée** : le lire dans `TeamDto.players`. `GET /players` ne renvoie que les joueurs du compte.
- **Doublons** : le serveur ne les détecte pas. `recordedBy` aide à les repérer.
