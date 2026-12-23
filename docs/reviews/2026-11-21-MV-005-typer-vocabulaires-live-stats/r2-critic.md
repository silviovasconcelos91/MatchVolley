---
type: critic-review
round: 2
bloquants: 0
majeurs: 0
mineurs: 0
en_attente: 3
---
# Revue critique round 2 — MV-005

Correctifs vérifiés dans le code (`git diff 74f3cbb` + fichiers non suivis) et dans les tests cités. La suite de 385 tests verts a été vérifiée par l'orchestrateur.

| ID | Verdict | Justification |
|----|---------|---------------|
| CRIT-001 | EN ATTENTE (utilisateur) | L'audit prod CA-0 est une action humaine. Condition de merge : A1 = A3 = 0, sinon il faut implémenter la lecture tolérante (Q2). Le durcissement des requêtes (trim) est validé sous CRIT-003. |
| CRIT-002 | EN ATTENTE (orchestrateur) | Build natif CA-10 et smoke tests sur le binaire, à faire après ce round. Sans résultat, CA-10 ne peut pas être coché. |
| CRIT-003 | VALIDÉ | Comportement accepté et figé par `LiveVocabularyDeserializationTest#should_read_value_when_surrounded_by_whitespace` et `LiveStatsControllerIT#should_store_canonical_value_when_posted_value_has_surrounding_whitespace` (stockage canonique relu en SQL natif). Il est documenté dans les deux docs de contrat. L'audit applique le même trim : `regexp_replace(…, '^[\x01-\x20]+\|[\x01-\x20]+$', '', 'g')` sur les 3 champs de A1 et les 4 de A3. Cela équivaut à `String.trim()`, car un JSONB ne peut pas contenir `\u0000`. `LiveVocabularyAuditIT` vérifie que les valeurs avec espaces ne sont pas comptées (compteurs 4 / 1 / 2 inchangés). |
| CRIT-004 | VALIDÉ | `GlobalExceptionHandler.java:94` : `log.warn("Unreadable request body: {}", ex.getMessage())`, émis seulement dans le cas 400. Le cas 413 ne journalise pas. Le message renvoyé au client reste propre. Couvert par `GlobalExceptionHandlerTest` (sortie capturée : le log contient le détail Jackson, la réponse non). Le contenu journalisé est le même message que celui que Spring journalisait avant, donc pas d'exposition nouvelle. |
| CRIT-005 | VALIDÉ | `JsonErrorMessages.java:40-43` et `:85-99` : le chemin est reconstruit depuis `streamReadContext()`, racine exclue, au même format que le chemin databind. L'absence de valeur est justifiée : le parseur est fermé, son buffer libéré, et le développeur a constaté l'échec au premier essai. Le format `Invalid value at <chemin>` existait déjà et figure dans la doc. Tests : `99999999999` et `1e400`. Le cas « syntaxe invalide » reste `Malformed`. |
| CRIT-006 | VALIDÉ | Correction dans le code, plus forte que le compteur A4 que je proposais. Une `category` null n'entre plus dans la map (`LiveStatsAnalysisService.java:102`), donc `getOrDefault` renvoie bien `neutral`. Bonus : `key` null est gardé avant `ATTACKS.contains`, car `Set.of(...).contains(null)` lève aussi une NPE. Les deux défauts étaient antérieurs. Le test `should_count_as_neutral_and_not_fail_when_stored_action_has_no_category_or_key` était rouge avant le correctif. L'argument pour ne pas ajouter A4 tient : le 500 n'existe plus, et A1/A3 comptent exactement ce que MV-005 rend nouvellement illisible. Le même correctif sur `key` null dans `PlayerService.toStats:102` est cohérent. |
| CRIT-007 | VALIDÉ | Les deux cas Jackson sont déplacés (pas supprimés) dans `LiveVocabularyDeserializationTest`. Le mapper est construit avec la vraie customisation (`new JacksonConfig().rejectNumbersForEnums().customize(builder)`), donc les tests exercent désormais `FAIL_ON_NUMBERS_FOR_ENUMS`. Deux cas ajoutés : casse et nombre. Le test de replay est renommé `should_not_count_point_without_scoredFor_when_replaying`. |
| CRIT-008 | EN ATTENTE (PO ou utilisateur) | Le développeur a raison de ne pas écrire lui-même dans la colonne « Par » des Décisions. La ligne proposée me convient. Il ne manque que la validation humaine, à inscrire dans le ticket avant le merge. Aucun désaccord sur le fond. |

## Nouveaux constats (code modifié depuis le round 1)

Aucun. Points relus sans constat :
- **Repli de `computeActions` pour une même clé.** Premier event avec `category` null, suivi d'un event `point` : la clé est maintenant classée `point`, alors qu'avant le code levait une NPE. C'est correct.
- **`countByKey.merge(null, …)`.** `LinkedHashMap` accepte une clé null, et l'action sort avec `key: null` dans le DTO. Pas de crash, et cela ne concerne que des données legacy.
- **Chemin reconstruit depuis le parseur.** Il ne contient que des noms de champs effectivement désérialisés. Une valeur ignorée (propriété inconnue) n'est jamais convertie. Rien de contrôlé par le client n'est donc reproduit sans borne.

## Restant avant merge (hors débat de code)
1. CRIT-001 : compteurs A1, A2 et A3 de la prod reportés dans le ticket. A1 = A3 = 0 est requis, sinon il faut implémenter la lecture tolérante et son IT.
2. CRIT-002 : `./mvnw -Pnative -DskipTests package` vert, et smoke tests sur le binaire.
3. CRIT-008 : ligne « CA-4 — chemin depuis la racine du body » ajoutée aux Décisions du ticket par le PO ou l'utilisateur.
