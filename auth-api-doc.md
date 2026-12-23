# API : authentification et règles communes — contrat front

Toutes les routes : `POST` (sauf `auth:verify`, `GET`), préfixe `/api/v1`, sans JWT. Réponses `{ data, message, status }`.

| Route | Corps | Succès | Erreurs |
|---|---|---|---|
| `auth:register` | `email`, `pseudo`, `password` | `201` | `400` champ invalide, `409` email ou pseudo déjà pris, `429` |
| `auth:login` | `email`, `password` | `200` `accessToken`, `refreshToken` | `400` identifiants faux, `403` email non vérifié, `429` |
| `auth:refresh` | `refreshToken` | `200` nouveaux tokens | `400` token absent, `409` token inconnu, expiré ou déjà utilisé |
| `auth:logout` | `refreshToken` | `200` | `400` token absent |
| `auth:verify?token=` | | `200` | `400` token absent ou mal formé, `404` inconnu, `410` expiré |
| `auth:resend-verification` | `email` | `200`, même réponse que le compte existe ou non | `429` |

## Règles d'inscription (`400`)

- `email` : adresse valide, 255 caractères max.
- `pseudo` : non vide, 100 caractères max. Les espaces en début et fin sont retirés : la réponse contient le pseudo enregistré.
- `password` : 8 caractères minimum, 72 octets maximum. Les comptes existants ne sont pas concernés.

## Limite de débit (`429`)

- `auth:login`, `auth:register` et `auth:resend-verification` partagent un compteur de **10 requêtes / minute / IP** (propriété `app.auth.rate-limit-per-minute`). En-tête `Retry-After` en secondes.
- Un seul email de vérification par heure et par compte : au-delà, `auth:resend-verification` répond `200` sans rien envoyer.
- `auth:refresh` n'est pas limité.

## Refresh token

Usage unique : de deux `auth:refresh` simultanés avec le même token, un seul réussit, l'autre reçoit `409`. Le front doit partager un seul appel de refresh entre ses requêtes parallèles en `401`.

## Règles communes à toute l'API

- Corps > 1 Mo : `413`, sur toutes les routes.
- Paramètre d'URL du mauvais type (`/teams/abc`) : `400` `Invalid value for parameter 'id'`.
- Paramètre d'URL obligatoire absent : `400` `Missing parameter '<nom>'`.
- `multipart/*` : `415`.
- Champs requis ou trop longs sur les équipes et joueurs (`name`, `numero`, `playerIds`, `city` 100 max, `logoColor` 20 max) : `400`.
- Joueurs d'une équipe (`GET /teams`, `GET /teams/{id}`) : `age` et `taille`, toujours `null` depuis la suppression des colonnes, ne sont plus renvoyés.
