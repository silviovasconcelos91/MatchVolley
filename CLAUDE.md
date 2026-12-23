# CLAUDE.md

## Projet
API REST backend de MatchVolley : gestion d'équipes/joueurs, stats live de match (saisie, analyse), sessions live publiques (overlay diffusé par code).
Consommée par un front séparé (Expo/web) — les contrats API sont documentés à la racine (`live-*.md`, `auth-api-doc.md`, `team-sharing-api-doc.md`).

## Stack
- Java 21, Spring Boot 4.1 (RC), Maven (`./mvnw`)
- PostgreSQL 16, JPA/Hibernate, migrations **Flyway** (`src/main/resources/db/migration`)
- Auth : Spring Security + **JWT** (jjwt) — access + refresh tokens, vérification email (Resend)
- MapStruct (mapping), Lombok, springdoc-openapi
- Déploiement : **GraalVM native image** (profil `native`) → Docker → Railway, via CI GitHub Actions sur push `master`

## Structure (`vasconcelos.volleymatch`)
```
controller/   → endpoints HTTP (aucune logique métier)
service/      → logique métier, validation
repository/   → Spring Data JPA
model/        → entités JPA et enums de vocabulaire du domaine (par domaine : live, match, player, team, user)
dto/          → records request/response (par domaine) + dto/common/ApiResponse
mapper/       → interfaces MapStruct
exception/    → exceptions métier, traduites en HTTP par config/GlobalExceptionHandler
config/       → sécurité, filtres (JWT, rate limit), hints native image
```

## Commandes
```bash
docker compose up -d postgres-test   # requis pour les tests *IT (Postgres sur :5433)
docker compose up -d postgres        # DB de dev (:5432)
./mvnw test                          # tous les tests : unitaires + *IT (Postgres de test requis ; aussi lancé par la CI avant le build natif)
./mvnw test -Dtest=PlayerServiceTest # un seul test
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
./mvnw -Pnative -DskipTests package  # build natif (comme la CI)
```

## Conventions

**Code**
- DTOs = `record` Java (avec `@Builder` si utile). Pas de classes mutables pour les DTOs.
- Injection par constructeur : `@RequiredArgsConstructor` + champs `final`. Pas de `@Autowired` sur champ (sauf tests).
- Nullabilité explicite : `Optional` en retour de repository/service, `orElseThrow` avec exception métier. Jamais de `.get()` nu.
- Pas d'import `*`.

**Mapping**
- Toujours MapStruct, jamais de mapping manuel entité ↔ DTO.
- `mapper/XxxMapper`, annoté `@Mapper(componentModel = "spring")`.

**Persistance**
- Tout changement de schéma = nouvelle migration `V{n+1}__description.sql`. Ne jamais modifier une migration existante.
- Prod en `ddl-auto=validate` : entité et migration doivent correspondre exactement.
- Attention : les tests utilisent `create-drop` avec Flyway désactivé → une migration cassée **n'est pas détectée par les tests**. Relire le SQL avec soin.
- Collections `LAZY` ; `@ManyToOne` et `@OneToOne` en `EAGER` explicite, car la native image ne sait pas créer de proxy à l'exécution (vérifié par `EntityFetchTypeTest`).

**Sécurité / multi-tenant**
- Toute donnée (team, player, match, live session) appartient à un utilisateur. Chaque requête doit filtrer par l'utilisateur courant — un user ne doit jamais voir les données d'un autre (`DataIsolationIT`).
- Exception : une équipe partagée (`team_members`) ouvre à ses membres la lecture de l'équipe, de son effectif, de ses matchs et de leurs stats. Saisir un match ou mener une session live demande le rôle `RECORDER` ; un `VIEWER` reçoit 403. Le droit d'un compte authentifié sur une équipe et ses matchs, rôle compris, se décide dans `TeamAccessService`, jamais dans un autre service (`TeamSharingIT`, `TeamRoleIT`). Une session live n'est pilotée que par son créateur (`LiveSessionService`), tant qu'il a le droit de saisir pour l'équipe. `/players` et le rattachement d'un joueur à une équipe restent réservés au propriétaire.
- Endpoints publics uniquement sous `/api/v1/public/**` et `/api/v1/auth:*`. `RateLimitFilter` limite `/public/**`, `auth:login`, `auth:register` et `auth:resend-verification` ; toute nouvelle route publique doit y être ajoutée. Il limite aussi `teams/{id}:addMember`, bien qu'elle exige un JWT. Tout le reste exige un JWT.

**API**
- Préfixe `/api/v1`.
- CRUD : REST classique → `GET /teams`, `POST /teams`, `PUT /teams/{id}`, `DELETE /teams/{id}`.
- Actions non-CRUD : style Google `ressource:action` → `/auth:login`, `/teams/{id}:assignPlayers`, `/live-sessions/{id}:end`.
- Toute réponse enveloppée dans `ApiResponse<T>` `{ data, message, status }`, erreurs comprises (exception connue : 401 de Spring Security, renvoyé brut par `SecurityConfig`).
- Erreurs : lever une exception de `exception/` (ou en créer une), mappée dans `GlobalExceptionHandler`. Pas de `ResponseEntity` d'erreur construit à la main dans les controllers. Conflit métier : `ConflictException`, jamais `IllegalArgumentException` (non mappée : 500).
- Réponses construites avec `ApiResponses.ok` / `created` / `error`.
- Codes utilisés : 200, 201, 400, 401, 403, 404, 409, 410 (session live terminée), 413, 415, 429.
- Changement de contrat API → mettre à jour le doc `.md` correspondant à la racine (consommé par le front).

**Native image (GraalVM)** — piège principal, la CI casse sinon
- Code passant par réflexion non détectable par AOT (projection JPQL `new ...`, `AttributeConverter`, (dé)sérialisation JSON manuelle) → déclarer un hint dans `config/NativeConfig`.
- JSON : Jackson **3** (`tools.jackson.*`), pas `com.fasterxml.jackson.databind` pour le nouveau code.
- Associations nécessaires hors transaction → fetch explicite (pas de lazy loading implicite en natif).
- Si doute, builder en natif localement avant de pousser sur `master`.

**Tests**
- Toujours écrire des tests pour une nouvelle logique (TDD privilégié).
- Unitaires : `XxxTest`, JUnit 5 + Mockito, sans contexte Spring.
- Intégration : `XxxIT`, étendent `BaseIT` (`@SpringBootTest` RANDOM_PORT, profil `test`, user authentifié fourni).
- Nommage : `should_[résultat]_when_[condition]`.
- Assertions AssertJ uniquement (`assertThat`, `assertThatThrownBy`). Pas de `assertTrue`/`assertEquals`.
- Lancer `./mvnw test` et vérifier que tout passe avant de déclarer une tâche terminée.

## Workflow de développement (agents)
Toute demande de feature, d'évolution ou de correction de bug produit passe par le pipeline, sans que l'utilisateur ait à taper de commande :
1. Skill `ticket` → agent `po` challenge la demande → ticket `docs/tickets/MV-xxx` (statut `PRÊT`) → confirmation utilisateur.
2. Skill `dev-debate` sur le ticket → `developer` implémente en TDD → `critic`, `perf`, `architect` relisent → débat → synthèse.
3. Hook Stop `review-gate` : tout code modifié sous `src/main` hors pipeline déclenche une revue `dev-debate --revue`.
Exceptions : questions, explications, revues, outillage `.claude/`, demande explicite de faire sans ticket.

## Interdits
- Modifier `application*.properties` ou `pom.xml` sans demande explicite.
- Ajouter une dépendance sans la signaler et justifier.
- Supprimer ou désactiver un test pour faire passer le build.
- Modifier une migration Flyway déjà existante.
- Commiter des secrets (clés JWT, API keys, mots de passe) — passer par variables d'environnement.
