# Live Stats — Contrat API

Payload envoyée par l'app mobile (React Native / Expo) au backend (Java / Spring Boot) via **"Envoyer et terminer"** en mode saisie temps réel.

---

## Endpoint

```
POST /api/v1/matches/{matchId}/live-stats
Content-Type: application/json
```

| Code | Cas |
|---|---|
| `201` | Match enregistré |
| `400` | Payload invalide : mêmes règles que `PUT /live-sessions/{id}/snapshot` (voir `live-overlay-api-doc.md`, « Règles de validation »), dont les règles du malus et du temps mort (voir « Règles dérivées »). Rien n'est enregistré. Réponse enveloppée `{ "data": null, "message": "...", "status": 400 }`. Valeur hors vocabulaire ou de mauvais type : `"message": "Invalid value 'MINE' at sets[0].events[2].team"` (chemin JSON, indices compris) ; JSON illisible : `"Malformed JSON request body"`. En plus des règles du snapshot, `matchId`, `teamId`, `teamName`, `recordedAt`, `setsWon.mine`, `setsWon.opp` et, par set, `scoreTeam` et `scoreOpp` sont requis |
| `401` | Token absent ou invalide |
| `403` | Le compte n'est que `VIEWER` de l'équipe : `Your role does not allow recording matches for the team`. Rien n'est enregistré |
| `404` | `teamId` inconnu, ou équipe d'un autre utilisateur non partagée avec le compte : `Team not found: <id>`. Rien n'est enregistré |
| `409` | `matchId` déjà enregistré |
| `413` | Body > 1 Mo, rien n'est enregistré (même limite que `PUT /live-sessions/{id}/snapshot`). Réponse : `{ "data": null, "message": "Request body exceeds 1 MB", "status": 413 }`. Un match réel en est loin (~320 octets par event, soit ~3 000 events) |

### Équipe partagée

Un membre `RECORDER` d'une équipe partagée (`team-sharing-api-doc.md`) peut enregistrer un match pour elle ; un membre `VIEWER` reçoit `403`, mais lit les matchs, leurs stats et leur analyse. Le match appartient à l'équipe : le propriétaire et tous les membres le voient, il compte dans les stats de saison, et `GET /teams/{id}/matches` indique dans `recordedBy` le pseudo de celui qui l'a saisi.

Si le membre est retiré ou devient `VIEWER` pendant la saisie, sa session live passe en `ENDED` et l'envoi final est refusé (`404` après un retrait, `403` pour un `VIEWER`) tant qu'il n'a pas le droit de saisir. Si ce droit lui est rendu et que le front a gardé les données, l'envoi est accepté (`201`), même avec le `liveSessionId` de la session terminée. Un match enregistré avant le changement reste dans l'équipe.

---

## Champs racine

| Champ | Type | Description |
|---|---|---|
| `matchId` | `string` | ID unique généré côté app (`String(Date.now())`) |
| `teamId` | `number` | ID de l'équipe qui saisit |
| `teamName` | `string` | Nom de l'équipe |
| `title` | `string` | Nom du match saisi en début de match (ex. `"VSL vs Grenoble"`). Renvoyé tel quel par `GET /teams/{id}/matches` |
| `venue` | `"home"` \| `"away"` | Domicile ou extérieur |
| `recordedAt` | `string` ISO 8601 | Horodatage d'envoi |
| `setsWon` | `{ mine: number, opp: number }` | Sets remportés (sets terminés uniquement) |
| `sets` | `SetPayload[]` | Events regroupés par set, ordonnés par `setNumber` |

## Objet `SetPayload`

| Champ | Type | Description |
|---|---|---|
| `setNumber` | `number` | Numéro du set (1–10). Au-delà de 5 sets : un set terminé à égalité (`wonBy: null`, tournoi au temps) ne compte pour personne, le match peut donc continuer |
| `scoreTeam` | `number` | Points de mon équipe dans ce set (dérivé des events, malus déduits ; peut être négatif) |
| `scoreOpp` | `number` | Points adversaire dans ce set (dérivé des events, malus déduits ; peut être négatif) |
| `wonBy` | `"mine"` \| `"opp"` \| `null` | `null` si set en cours ou scores égaux |
| `events` | `EventPayload[]` | Events du set, ordonnés par `sequence` (repart à 1 par set) |

## Objet `EventPayload`

| Champ | Type | Description |
|---|---|---|
| `id` | `string` | ID unique de l'event |
| `sequence` | `number` | Ordre dans le set (commence à 1) |
| `ts` | `number` | Timestamp UNIX ms (horloge locale app) |
| `team` | `"mine"` \| `"opp"` | Équipe qui réalise l'action (pour un temps mort : l'équipe qui l'a demandé ; pour un malus : l'équipe pénalisée) |
| `player` | `PlayerPayload` \| `null` | Joueur. `null` uniquement pour un temps mort (`action.key == "timeout"`) ou un malus (`action.key == "malus"`) |
| `action` | `ActionPayload` | Action réalisée |
| `trajectory` | `TrajectoryPayload` \| `null` | `null` si action sans zone |
| `scoredFor` | `"mine"` \| `"opp"` \| `null` | Règle : `point` → team, `fault` → adversaire, `neutral` → `null`, `malus` → `null` |
| `malusAmount` | `1` \| `2` \| `null` | Points retirés à `team` en début de set. Malus uniquement ; `null` (ou absent) pour tout autre event |

### `PlayerPayload`

| Champ | Type | Description |
|---|---|---|
| `id` | `number` \| `null` | ID interne (`null` pour adversaire) |
| `jersey` | `number` | Numéro de maillot |
| `name` | `string` | Nom complet ou `"Adv #N"` pour adversaire |
| `position` | `number` \| `null` | Zone terrain 1–6 au moment de l'action |
| `poste` | `"R4"` \| `"Central"` \| `"Passeur"` \| `"Pointu"` \| `"Libero"` \| `null` | Poste du joueur pendant le set. `null` pour l'adversaire. Sert à l'analyse par set et aux stats saison par poste. Valeur hors liste → 400 |

### `ActionPayload`

| Champ | Type | Valeurs |
|---|---|---|
| `key` | `string` | `attack_pt`, `ace`, `block_pt`, `relance_pt`, `attack_fault`, `serve_fault`, `recv_fault`, `fault`, `good_recv`, `bad_recv`, `block_touch`, `serve_in`, `attack_no_pt`, `timeout`, `malus` |
| `label` | `string` | Label FR lisible |
| `category` | `"point"` \| `"fault"` \| `"neutral"` \| `"malus"` | Catégorie (`malus` uniquement avec `key == "malus"`) |

### `TrajectoryPayload`

| Champ | Type | Description |
|---|---|---|
| `from` | `number` \| `null` | Zone départ (1–6). `null` pour ace/service (pas de zone départ) |
| `to` | `number` | Zone d'arrivée (1–6) |

---

## Exemple complet — 2 sets terminés + 1 en cours

```json
{
  "matchId": "1749131000000",
  "teamId": 42,
  "teamName": "Les Lynx",
  "title": "Les Lynx vs Grenoble",
  "venue": "home",
  "recordedAt": "2026-06-06T14:45:00.000Z",
  "setsWon": { "mine": 1, "opp": 1 },
  "sets": [

    {
      "setNumber": 1,
      "scoreTeam": 3,
      "scoreOpp": 2,
      "wonBy": "mine",
      "events": [
        {
          "id": "evt_1749131100000_1",
          "sequence": 1,
          "ts": 1749131100000,
          "team": "mine",
          "player": { "id": 3, "jersey": 7, "name": "Dupont", "position": 4, "poste": "R4" },
          "action": { "key": "attack_pt", "label": "Attaque", "category": "point" },
          "trajectory": { "from": 4, "to": 1 },
          "scoredFor": "mine"
        },
        {
          "id": "evt_1749131108000_2",
          "sequence": 2,
          "ts": 1749131108000,
          "team": "mine",
          "player": { "id": 5, "jersey": 12, "name": "Martin", "position": 1, "poste": "Passeur" },
          "action": { "key": "ace", "label": "Ace", "category": "point" },
          "trajectory": { "from": null, "to": 5 },
          "scoredFor": "mine"
        },
        {
          "id": "evt_1749131115000_3",
          "sequence": 3,
          "ts": 1749131115000,
          "team": "opp",
          "player": { "id": null, "jersey": 9, "name": "Adv #9", "position": 1, "poste": null },
          "action": { "key": "attack_pt", "label": "Attaque", "category": "point" },
          "trajectory": { "from": 2, "to": 6 },
          "scoredFor": "opp"
        },
        {
          "id": "evt_1749131122000_4",
          "sequence": 4,
          "ts": 1749131122000,
          "team": "mine",
          "player": { "id": 8, "jersey": 4, "name": "Bernard", "position": 3, "poste": "Central" },
          "action": { "key": "block_pt", "label": "Contre", "category": "point" },
          "trajectory": null,
          "scoredFor": "mine"
        },
        {
          "id": "evt_1749131130000_5",
          "sequence": 5,
          "ts": 1749131130000,
          "team": "opp",
          "player": { "id": null, "jersey": 5, "name": "Adv #5", "position": 4, "poste": null },
          "action": { "key": "attack_pt", "label": "Attaque", "category": "point" },
          "trajectory": { "from": 4, "to": 1 },
          "scoredFor": "opp"
        }
      ]
    },

    {
      "setNumber": 2,
      "scoreTeam": 2,
      "scoreOpp": 3,
      "wonBy": "opp",
      "events": [
        {
          "id": "evt_1749131200000_6",
          "sequence": 1,
          "ts": 1749131200000,
          "team": "mine",
          "player": { "id": 5, "jersey": 12, "name": "Martin", "position": 1, "poste": "Passeur" },
          "action": { "key": "serve_fault", "label": "Faute service", "category": "fault" },
          "trajectory": null,
          "scoredFor": "opp"
        },
        {
          "id": "evt_1749131208000_7",
          "sequence": 2,
          "ts": 1749131208000,
          "team": "mine",
          "player": { "id": 3, "jersey": 7, "name": "Dupont", "position": 4, "poste": "R4" },
          "action": { "key": "attack_no_pt", "label": "Attaque (sans pt)", "category": "neutral" },
          "trajectory": { "from": 4, "to": 3 },
          "scoredFor": null
        },
        {
          "id": "evt_1749131215000_8",
          "sequence": 3,
          "ts": 1749131215000,
          "team": "opp",
          "player": { "id": null, "jersey": 3, "name": "Adv #3", "position": 3, "poste": null },
          "action": { "key": "fault", "label": "Faute", "category": "fault" },
          "trajectory": null,
          "scoredFor": "mine"
        },
        {
          "id": "evt_1749131222000_9",
          "sequence": 4,
          "ts": 1749131222000,
          "team": "mine",
          "player": { "id": 2, "jersey": 2, "name": "Petit", "position": 5, "poste": "Libero" },
          "action": { "key": "recv_fault", "label": "Réception", "category": "fault" },
          "trajectory": null,
          "scoredFor": "opp"
        },
        {
          "id": "evt_1749131230000_10",
          "sequence": 5,
          "ts": 1749131230000,
          "team": "opp",
          "player": { "id": null, "jersey": 7, "name": "Adv #7", "position": 2, "poste": null },
          "action": { "key": "attack_pt", "label": "Attaque", "category": "point" },
          "trajectory": { "from": 2, "to": 6 },
          "scoredFor": "opp"
        }
      ]
    },

    {
      "setNumber": 3,
      "scoreTeam": 1,
      "scoreOpp": 0,
      "wonBy": null,
      "events": [
        {
          "id": "evt_1749131300000_11",
          "sequence": 1,
          "ts": 1749131300000,
          "team": "mine",
          "player": { "id": 11, "jersey": 9, "name": "Leclerc", "position": 1, "poste": "Pointu" },
          "action": { "key": "serve_in", "label": "Service réussi", "category": "neutral" },
          "trajectory": { "from": null, "to": 2 },
          "scoredFor": null
        },
        {
          "id": "evt_1749131307000_12",
          "sequence": 2,
          "ts": 1749131307000,
          "team": "mine",
          "player": { "id": 3, "jersey": 7, "name": "Dupont", "position": 4, "poste": "R4" },
          "action": { "key": "attack_pt", "label": "Attaque", "category": "point" },
          "trajectory": { "from": 4, "to": 5 },
          "scoredFor": "mine"
        }
      ]
    }

  ]
}
```

---

## Règles dérivées

- `scoreTeam` / `scoreOpp` : comptés depuis les events (`scoredFor`), moins les `malusAmount` des malus de l'équipe. Backend peut recalculer ; à la soumission finale (`POST …/live-stats`) il stocke les valeurs reçues telles quelles.
- `setsWon` : mis à jour uniquement quand "Set suivant" est validé. Le set en cours n'y figure pas encore.
- `wonBy: null` : set encore en cours **ou** scores à égalité.
- `sequence` repart à `1` à chaque nouveau set.
- `trajectory.from: null` pour ace et service réussi (zone départ non saisie).
- `player.id: null` pour tous les events adversaires.
- **Temps mort** (règles imposées par le serveur : `400` sinon) : event `action: { key: "timeout", label: "Temps mort", category: "neutral" }`, `team` = équipe qui l'a demandé, `player: null`, `trajectory: null`, `scoredFor: null`. Un temps mort avec `player` non `null` → `400` `set N: event S: timeout must have player null`. Placé à sa position dans la séquence du set. Ignoré dans le score, les stats d'actions et les stats joueur.
- **Vocabulaires fermés** : `team`, `scoredFor`, `wonBy` (`mine` | `opp`), `action.category` (`point` | `fault` | `neutral` | `malus`) et `poste` sont sensibles à la casse (les espaces en début et fin sont ignorés : `" mine"` est lu et stocké `mine`) ; toute autre valeur (dont un nombre) → `400` `Invalid value '<valeur>' at <chemin>`. `action.key` reste ouvert : une clé inconnue du serveur est acceptée et comptée sous son nom.
- **Malus** (règles imposées par le serveur : `400` sinon) : handicap fixé en début de set, event `action: { key: "malus", label: "Malus", category: "malus" }`, `team` = équipe **pénalisée**, `malusAmount` ∈ `1` | `2`, `player: null`, `trajectory: null`, `scoredFor: null`. Au plus un malus par équipe et par set, de `sequence` inférieure à celle de tout event avec `scoredFor != null` (un temps mort ou une action neutre peut le précéder). Score d'un set = nombre d'events `scoredFor == équipe` − `malusAmount` des malus de l'équipe : il peut être négatif (ex. `-2` avant le premier point). Un malus n'est pas un point : ignoré pour le service, les derniers points, les meilleurs marqueurs et les stats d'actions.

---

## Zones terrain (numérotation FIVB)

```
                  ┌─────┬─────┬─────┐
  ADVERSAIRE      │  4  │  3  │  2  │  (avant — proche du filet)
                  ├─────┼─────┼─────┤
                  │  5  │  6  │  1  │  (arrière)
  ════════════════╪═════╪═════╪═════╡  ← FILET
  MON ÉQUIPE      │  4  │  3  │  2  │  (avant — proche du filet)
                  ├─────┼─────┼─────┤
                  │  5  │  6  │  1  │  (arrière)
                  └─────┴─────┴─────┘
```

`trajectory.from` = zone de l'équipe qui frappe · `trajectory.to` = zone adverse où la balle retombe
