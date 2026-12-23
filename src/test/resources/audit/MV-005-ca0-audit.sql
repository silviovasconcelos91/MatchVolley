-- MV-005 / CA-0 : audit des vocabulaires fermés avant passage en enums (lecture stricte).
-- Lecture seule. Chaque requête renvoie une ligne : un compteur.
-- Vérifiée par LiveVocabularyAuditIT (lignes fautives insérées en base de test).
--
-- Règle de lecture reproduite : Jackson (2 et 3) lit une constante d'enum après avoir retiré les caractères <= U+0020
-- en début et fin (String.trim), sensible à la casse. ' mine' est donc lu comme mine et ne compte pas ; 'MINE', 'Point',
-- un nombre ou un booléen comptent. Une valeur null ou absente ne compte pas (lue comme null, sans erreur).

-- A1. Events stockés hors vocabulaire dans match_live_set_events.events (bloquant si > 0) :
--     team ou scoredFor hors 'mine'/'opp', action.category hors 'point'/'fault'/'neutral'/'malus'.
SELECT count(*) AS events_hors_vocabulaire
FROM match_live_set_events e
CROSS JOIN LATERAL jsonb_array_elements(e.events) ev
WHERE (jsonb_typeof(ev -> 'team') <> 'null'
       AND regexp_replace(ev ->> 'team', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
   OR (jsonb_typeof(ev -> 'scoredFor') <> 'null'
       AND regexp_replace(ev ->> 'scoredFor', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
   OR (jsonb_typeof(ev -> 'action' -> 'category') <> 'null'
       AND regexp_replace(ev -> 'action' ->> 'category', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
           NOT IN ('point', 'fault', 'neutral', 'malus'));

-- A2. Temps morts portant un joueur dans match_live_set_events.events (non bloquant, couvert par CA-12).
SELECT count(*) AS temps_morts_avec_joueur
FROM match_live_set_events e
CROSS JOIN LATERAL jsonb_array_elements(e.events) ev
WHERE ev -> 'action' ->> 'key' = 'timeout'
  AND jsonb_typeof(ev -> 'player') = 'object';

-- A3. Snapshots de sessions live hors vocabulaire dans live_sessions.snapshot (bloquant si > 0) :
--     mêmes règles que A1 sur les events, plus sets[].wonBy. Sessions expirées comprises (supprimées sous 1 h).
SELECT count(*) AS snapshots_hors_vocabulaire
FROM live_sessions l
WHERE l.snapshot IS NOT NULL
  AND jsonb_typeof(l.snapshot -> 'sets') = 'array'
  AND EXISTS (
      SELECT 1
      FROM jsonb_array_elements(l.snapshot -> 'sets') st
      WHERE (jsonb_typeof(st -> 'wonBy') <> 'null'
             AND regexp_replace(st ->> 'wonBy', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
         OR (jsonb_typeof(st -> 'events') = 'array' AND EXISTS (
             SELECT 1
             FROM jsonb_array_elements(st -> 'events') ev
             WHERE (jsonb_typeof(ev -> 'team') <> 'null'
                    AND regexp_replace(ev ->> 'team', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g') NOT IN ('mine', 'opp'))
                OR (jsonb_typeof(ev -> 'scoredFor') <> 'null'
                    AND regexp_replace(ev ->> 'scoredFor', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
                        NOT IN ('mine', 'opp'))
                OR (jsonb_typeof(ev -> 'action' -> 'category') <> 'null'
                    AND regexp_replace(ev -> 'action' ->> 'category', '^[\x01-\x20]+|[\x01-\x20]+$', '', 'g')
                        NOT IN ('point', 'fault', 'neutral', 'malus')))));
