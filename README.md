# EveryThingCRms

A small CRM (Customer Relationship Management) backend built with Spring Boot.
It stores **leads** (people who may become customers) in PostgreSQL and exposes a REST API to
create, read, update, delete, search and count them. Every lead has a unique email and a unique phone
number, and every error comes back in one standard JSON format (ProblemDetail).
It also contains a small in-memory **users** practice API from the first Spring Boot lessons.

| Area | Technology |
|------|------------|
| Language | Java 17 |
| Framework | Spring Boot 4.1 (Spring MVC, Spring Data JPA, Bean Validation, Actuator) |
| Database | PostgreSQL (tables created by Hibernate `ddl-auto: update`) |
| Build | Maven (wrapper `./mvnw`) |
| Tests | JUnit 5, Mockito, Spring MockMvc, Testcontainers (real PostgreSQL in Docker) |
| CI | GitHub Actions (`.github/workflows/ci.yml` runs `./mvnw -B verify`) |
| API client | Postman collection in `postman/EveryThingCRms.postman_collection.json` |

---

## 1. Architecture

```mermaid
flowchart LR
    Client[Postman / frontend] -->|HTTP JSON| LC[LeadController]
    Client -->|HTTP JSON| HC[HelloController]
    LC -->|LeadRequest DTO| LS[LeadService]
    LS --> LR[LeadRepository<br/>Spring Data JPA]
    LR -->|SQL| DB[(PostgreSQL<br/>table: leads)]
    HC --> US[UserService<br/>in-memory list]
    LC -. exceptions .-> GEH[GlobalExceptionHandler]
    GEH -->|ProblemDetail JSON<br/>400 / 404 / 409| Client
    DDL[DemoDataLoader] -->|2 sample leads<br/>on empty table| LR
```

- **LeadController** (`controller/LeadController.java`) - only HTTP work: reads the path, query
  parameters and JSON body, calls `LeadService`, picks the status code (200, 201, 204). It has no
  `if/else` for errors.
- **LeadService** (`service/LeadService.java`) - all business rules: normalise email (lower case)
  and status (upper case), reject unknown statuses, reject duplicate id/email/phone, run each
  operation inside a database transaction.
- **LeadRepository** (`repository/LeadRepository.java`) - Spring Data JPA interface. Spring writes
  the SQL from the method names (`existsByEmail`, `findByStatus`, `deleteByStatus` ...).
- **Lead** (`entity/Lead.java`) - JPA entity = one row of table `leads`. Holds the unique
  constraints and the `@Version` column for optimistic locking.
- **GlobalExceptionHandler** (`exception/GlobalExceptionHandler.java`) - turns exceptions into
  HTTP errors with one JSON shape (RFC 9457 ProblemDetail).
- **DemoDataLoader** (`config/DemoDataLoader.java`) - inserts two sample leads at startup if the
  table is empty (switched off in tests with `crm.demo-data.enabled=false`).
- **HelloController + UserService** - practice API; users live in a Java list in memory, not in the
  database, and reset on every restart.

---

## 2. Project structure

```
src/main/java/com/everythingcrms
├── EveryThingCRmsApplication.java      main class, starts Spring Boot
├── controller
│   ├── LeadController.java             all /leads endpoints
│   └── HelloController.java            practice: GET /, /users endpoints
├── service
│   ├── LeadService.java                lead business rules + transactions
│   └── UserService.java                practice: users kept in a CopyOnWriteArrayList
├── repository
│   └── LeadRepository.java             Spring Data JPA queries on table leads
├── entity
│   ├── Lead.java                       JPA entity (table leads, unique email/phone, @Version)
│   └── UserTest.java                   practice user object (not a JPA entity)
├── dto
│   ├── LeadRequest.java                JSON body for create/update, with validation annotations
│   └── LeadPageResponse.java           JSON for GET /leads/page (content + paging numbers)
├── exception
│   ├── GlobalExceptionHandler.java     exception -> ProblemDetail (400/404/409)
│   ├── LeadNotFoundException.java      -> 404
│   ├── DuplicateLeadException.java     -> 409
│   └── InvalidLeadStatusException.java -> 400 (status in URL)
└── config
    └── DemoDataLoader.java             sample data on startup
src/main/resources/application.yaml     DB connection (env variables), JPA, actuator
src/test/java/com/everythingcrms
├── TestcontainersConfiguration.java    starts postgres:16-alpine for Spring tests
├── EveryThingCRmsApplicationTests.java context starts with a real DB
├── service/LeadServiceTest.java        unit tests (Mockito) for LeadService rules
├── service/UserServiceTest.java        practice user service tests
├── controller/LeadControllerTest.java  @WebMvcTest: status codes + ProblemDetail body
├── controller/HelloControllerTest.java practice controller tests
└── integration/LeadApiIntegrationTest.java  full stack + PostgreSQL: lifecycle, 409s, DB constraint, race
```

---

## 3. Database

One table, created by Hibernate from `Lead.java`:

**Table `leads`**

| Column | Type | Rule | Why |
|--------|------|------|-----|
| `id` | varchar(64) | **Primary key** | Identifies a lead. Sent by the client (`POST /leads`) or a random UUID (`POST /leads/auto`). The PK also blocks two leads with the same id. |
| `name` | varchar(255) | not null | |
| `email` | varchar(254) | not null, **unique (`uk_leads_email`)** | Duplicate protection. Stored in lower case, so `A@x.com` and `a@x.com` hit the same unique key. |
| `phone` | varchar(20) | not null, **unique (`uk_leads_phone`)** | Duplicate protection: one lead per phone number. |
| `status` | varchar(20) | not null, **index `idx_leads_status`** | Always one of `NEW`, `CONTACTED`, `QUALIFIED`, `LOST`, stored upper case. Indexed because several endpoints filter or count by it. |
| `version` | bigint | `@Version` | Optimistic locking: every UPDATE has `WHERE version = ?`. Hidden from JSON (`@JsonIgnore`). |

**Indexes:** PostgreSQL automatically creates a unique index for the primary key and for each unique
constraint, so lookups by `id`, `email` (`GET /leads/search`) and `phone` are index lookups.
`idx_leads_status` (declared in `@Table(indexes = ...)` on `Lead`) serves `findByStatus`,
`countByStatus`, `deleteByStatus` and the summary. There is **no** index for the name search
(`LIKE '%keyword%'` cannot use a normal B-tree index anyway, see "Known limits").

**Why both a service check and a DB constraint?** `LeadService` first calls `existsByEmail` /
`existsByPhone` so the client gets a clear message ("A lead with email ... already exists").
But two requests that arrive at the same moment can both pass that check. The unique constraint is
the real guard: the second INSERT fails with `DataIntegrityViolationException`, and
`GlobalExceptionHandler.handleConstraintViolation` answers **409**, not 500.
This is proven by `LeadApiIntegrationTest.concurrentCreatesWithSameEmailProduceExactlyOneLead`
(8 parallel requests, exactly 1 x 201 and 7 x 409).

---

## 4. API walkthrough

Base URL: `http://localhost:8080`. **No authentication** - every endpoint is open (see Known limits).
Errors always look like:

```json
{ "type": "about:blank", "title": "Conflict", "status": 409,
  "detail": "A lead with email rahul@gmail.com already exists", "instance": "/leads/auto" }
```

Validation errors add an `errors` map: `{"detail":"Invalid Lead Data","errors":{"email":"email must be a valid email address"}}`.

Lead request body (`LeadRequest`) rules: `name` required; `email` required and valid; `phone`
required, 7-15 digits with optional `+`; `status` required, one of NEW/CONTACTED/QUALIFIED/LOST
(any case); `id` only used by `POST /leads`.

### 4.1 POST /leads/auto - create a lead, server generates the id

Request:
```json
{ "name": "Rahul Kumar", "email": "Rahul@Gmail.com", "phone": "9000000001", "status": "new" }
```
Response `201 Created`:
```json
{ "id": "6f1c...-uuid", "name": "Rahul Kumar", "email": "rahul@gmail.com", "phone": "9000000001", "status": "NEW" }
```
**Flow:** `LeadController.createLeadWithAutoId()` -> `LeadService.createLeadWithAutoId()` ->
`LeadService.saveNewLead()` -> `LeadRepository.existsByEmail()`, `existsByPhone()`, `saveAndFlush()` -> table `leads`
1. Spring parses JSON into `LeadRequest`; `@Valid` checks the annotations. If any fail, the
   controller is not called and the client gets 400 with every field error.
2. The service creates a random UUID as id.
3. Email is trimmed + lower-cased, status upper-cased (`normalizeEmail`, `normalizeStatus`).
4. `existsByEmail` / `existsByPhone` -> if taken, `DuplicateLeadException` -> 409.
5. `saveAndFlush` sends the INSERT immediately, so a constraint error is thrown inside the method.
6. Controller returns 201 with the saved lead.

**Interview angles**
- *Duplicate request / idempotency:* sending the same body twice gives 201 then 409 (same email),
  so a client retry cannot create a second lead for the same person. There is no
  `Idempotency-Key` header, so the retry gets 409 instead of the original 201 response.
- *Race condition:* two parallel creates with the same email -> both may pass `existsByEmail`, the
  DB unique constraint stops the second -> 409. Tested by `concurrentCreatesWithSameEmailProduceExactlyOneLead`.
- *Why UUID and not "count + 1":* the old in-memory version used `list.size() + 1`, which re-uses an
  id after a delete. A random UUID never collides.
- *Transaction:* `@Transactional` on `createLeadWithAutoId`; if the INSERT fails nothing is saved.
- *Validation:* Bean Validation on `LeadRequest`; handled in `GlobalExceptionHandler.handleMethodArgumentNotValid`.
- *DB down:* the connection pool cannot get a connection, the request fails with Spring's default
  500 error and `/actuator/health` reports `DOWN`.

### 4.2 POST /leads - create a lead with a client-chosen id

Request: same body plus `"id": "L100"`. Response `201 Created` with the lead.

**Flow:** `LeadController.createLeadWithId()` -> `LeadService.createLeadWithId()` ->
`LeadRepository.existsById()` -> `LeadService.saveNewLead()` (same steps as 4.1).
1. Validation as above.
2. Blank/missing id -> `IllegalArgumentException` -> 400 ("id is required for POST /leads").
3. `existsById` -> already used -> 409.
4. Same email/phone checks and INSERT as 4.1.

**Interview angles**
- *Idempotency:* the client-chosen id makes a retry safe - the second call gets 409 because the id
  exists. A race on the same id is stopped by the primary key (also mapped to 409).
- *Why `@Version` matters here:* with an assigned id, Spring Data decides "new or existing?" from the
  `version` field (null = new), so `save` does an INSERT instead of a hidden SELECT + merge.

### 4.3 GET /leads - list all leads
Response `200` with an array (`[]` when empty).
**Flow:** `LeadController.getLeads()` -> `LeadService.getAllLeads()` -> `LeadRepository.findAll()`.
*Angles:* read-only transaction (`@Transactional(readOnly = true)`); returns every row - use
`GET /leads/page` (4.3b) for large tables.

### 4.3b GET /leads/page?page=0&size=20 - one page of leads
Response `200`:
```json
{ "content": [ { "id": "2", "name": "Asha", "email": "a@gmail.com", "phone": "9000000001", "status": "NEW" } ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1 }
```
`400` if `page` < 0 or `size` is not 1-100.
**Flow:** `LeadController.getLeadsPage()` -> `LeadService.getLeadsPage()` -> `LeadRepository.findAll(PageRequest)`
(`select ... order by name, id limit ? offset ?` plus a `count(*)`).
*Angles:* sorted by name **and id**, so the order is stable and a lead never shows on two pages;
`MAX_PAGE_SIZE` = 100 stops a client from asking for the whole table at once; a small `LeadPageResponse`
DTO is returned instead of Spring's `Page` so the JSON shape stays simple. Offset paging gets slower for
very deep pages (keyset paging would fix that). Test: `pagingReturnsLeadsSortedByNameAcrossPages`.

### 4.4 GET /leads/{id} - one lead
Response `200` with the lead, or `404` ProblemDetail "No lead found with id 99".
**Flow:** `LeadController.getLeadById()` -> `LeadService.getLeadById()` -> `LeadService.findLeadOrThrow()` -> `LeadRepository.findById()` (primary key lookup).

### 4.5 PUT /leads/{id} - full update
Request: full `LeadRequest` body (id in body ignored). Response `200` with the updated lead.

**Flow:** `LeadController.updateLead()` -> `LeadService.updateLead()` ->
`LeadRepository.findById()`, `existsByEmailAndIdNot()`, `existsByPhoneAndIdNot()`, `saveAndFlush()`
1. Validation (400 on bad body).
2. Load the lead or 404.
3. The new email/phone may be its own old value, but must not belong to a **different** lead
   (`...AndIdNot` queries) -> otherwise 409.
4. Copy all fields, `saveAndFlush` runs `UPDATE ... WHERE id = ? AND version = ?`.

**Interview angles**
- *Idempotency:* PUT is idempotent - sending the same body twice leaves the same row.
- *Concurrency:* `@Version` (optimistic locking). If another transaction updated the row between our
  read and our write, the UPDATE matches 0 rows, Hibernate throws
  `ObjectOptimisticLockingFailureException` and `GlobalExceptionHandler.handleOptimisticLock` returns 409.
  Note: the client does not send the version, so this protects the read-modify-write inside one
  request, not "user A edited an old copy on screen" (Known limits).
- *Race on unique email:* still guarded by the DB constraint -> 409.

### 4.6 PATCH /leads/{id}/status?status=CONTACTED - change only the status
Response `200` with the lead; `400` for an unknown or missing status; `404` for unknown id.
**Flow:** `LeadController.updateLeadStatus()` -> `LeadService.updateLeadStatus()` ->
`normalizeStatus()` (checked **before** any DB call) -> `findLeadOrThrow()` -> `LeadRepository.saveAndFlush()`.
*Angles:* idempotent (same status twice = same result); optimistic locking as in 4.5; missing
`status` parameter -> 400 from Spring, already ProblemDetail because `GlobalExceptionHandler`
extends `ResponseEntityExceptionHandler`.

### 4.7 DELETE /leads/{id}
Response `204 No Content`, or `404`.
**Flow:** `LeadController.deleteLeadById()` -> `LeadService.deleteLeadById()` -> `findLeadOrThrow()` -> `LeadRepository.delete()`.
*Angles:* deleting twice gives 204 then 404 - the end state is the same (idempotent outcome,
different status code). Hard delete; no soft-delete / audit trail.

### 4.8 GET /leads/status/{status} - leads with one status
Response `200` with an array; `400` for an unknown status (e.g. `WON`).
**Flow:** `LeadController.getLeadsByStatus()` -> `LeadService.getLeadsByStatus()` -> `normalizeStatus()` -> `LeadRepository.findByStatus()`.
*Angles:* status in a URL cannot use `@Pattern` on a DTO, so `LeadService.normalizeStatus` throws
`InvalidLeadStatusException` -> 400. Case-insensitive because it is upper-cased first.

### 4.9 GET /leads/status/{status}/count
Response `200` with a number, e.g. `3`.
**Flow:** `LeadController.countLeadsByStatus()` -> `LeadService.countLeadsByStatus()` -> `LeadRepository.countByStatus()` (`select count(*) ... where status = ?`, the database counts, no rows loaded).

### 4.10 DELETE /leads/status/{status} - bulk delete
Response `200` `{"message":"Leads deleted successfully","deletedCount":2}`; `404` if none matched; `400` for an unknown status.
**Flow:** `LeadController.deleteLeadsByStatus()` -> `LeadService.deleteLeadsByStatus()` -> `LeadRepository.deleteByStatus()`.
*Angles:* `@Transactional` - all matching leads are deleted or none. Spring Data's derived delete
loads the rows and deletes them one by one (simple, fine for small numbers; a bulk
`@Modifying` query would be faster for thousands).

### 4.11 GET /leads/search?email=...
Response `200` with the lead or `404`.
**Flow:** `LeadController.getLeadByEmail()` -> `LeadService.getLeadByEmail()` -> `LeadRepository.findByEmail()` (uses the unique index on email).
*Angles:* the search email is lower-cased first, matching how it is stored, so search is case-insensitive.

### 4.12 GET /leads/search/name?keyword=...
Response `200` with leads whose name contains the keyword (case-insensitive); `400` for a blank keyword.
**Flow:** `LeadController.searchLeadsByName()` -> `LeadService.searchLeadsByName()` -> `LeadRepository.findByNameContainingIgnoreCase()` (`lower(name) like %keyword%`).
*Angles:* parameters are bound by JPA, so no SQL injection; a leading `%` cannot use an index (Known limits).

### 4.13 GET /leads/summary
Response `200`:
```json
{ "totalLeads": 4, "newLeads": 1, "contactedLeads": 2, "qualifiedLeads": 1, "lostLeads": 0 }
```
**Flow:** `LeadController.getLeadSummary()` -> `LeadService.getLeadSummary()` -> `LeadRepository.count()` + `countByStatus()` x 4.
*Angles:* one read-only transaction; 5 small count queries; a `LinkedHashMap` keeps the key order in the JSON.

### 4.14 Practice users API (in memory)

| Method + path | Flow | Result |
|---------------|------|--------|
| `GET /` | `HelloController.sayHello()` | `"Hello World"` |
| `GET /users` | `HelloController.getUsers()` -> `UserService.getAllUsers()` | list |
| `GET /users/{id}` | `HelloController.getUserById()` -> `UserService.getUserById()` | 200 / 404 |
| `POST /users` | `HelloController.addUser()` -> `UserService.userExists()`, `addUser()` | 201 / 409 if id exists |
| `PUT /user/{id}` (singular path) | `HelloController.updateUser()` -> `UserService.updateUserById()` | 200 / 404 |
| `DELETE /users/{id}` | `HelloController.deleteUserById()` -> `UserService.deleteUserById()` | 204 / 404 |

Users are stored in a `CopyOnWriteArrayList` because one `UserService` object is shared by all request
threads; a plain `ArrayList` can break when two requests add or remove at the same time.
The `userExists` + `addUser` pair is still check-then-act (two parallel POSTs with the same id could
both pass) - acceptable for a practice API with no database.

### 4.15 GET /actuator/health
`{"status":"UP"}` when the app and its database connection are healthy, `DOWN` otherwise.

---

## 5. Cross-cutting

- **Security:** none. No login, no roles; every endpoint is public. (A real CRM would add Spring
  Security + JWT and per-owner checks.)
- **Error handling:** `GlobalExceptionHandler` extends Spring's `ResponseEntityExceptionHandler`, so
  both our own exceptions and Spring's built-in ones (missing parameter, broken JSON, unknown URL,
  wrong method) return ProblemDetail.

  | Exception | Status |
  |-----------|--------|
  | `MethodArgumentNotValidException` (bad body) | 400 + `errors` map |
  | `InvalidLeadStatusException`, `IllegalArgumentException` | 400 |
  | `LeadNotFoundException` | 404 |
  | `DuplicateLeadException` | 409 |
  | `DataIntegrityViolationException` (DB unique/PK constraint) | 409 |
  | `ObjectOptimisticLockingFailureException` (`@Version` conflict) | 409 |

- **Transactions:** every public `LeadService` method has `@Transactional` (reads use `readOnly = true`).
  A failure inside a write method rolls back everything that method did.
- **Caching / rate limiting:** not implemented.
- **Logging:** SQL is printed (`spring.jpa.show-sql: true`); constraint violations are logged at WARN
  by `GlobalExceptionHandler.handleConstraintViolation`.
- **Config:** `application.yaml` reads `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` from the environment,
  with local defaults (`localhost:5432`, `postgres`/`postgres`). No real password is committed.
  `crm.demo-data.enabled` turns the sample data on/off.

---

## 6. How to run

```bash
# 1. start PostgreSQL locally (Docker)
docker run -d --name crm-db -p 5432:5432 -e POSTGRES_PASSWORD=postgres postgres:16

# 2. start the app (uses the defaults above)
./mvnw spring-boot:run

# or point it at another database
DB_URL=jdbc:postgresql://host:5432/crm DB_USERNAME=me DB_PASSWORD=secret ./mvnw spring-boot:run
```

Then import `postman/EveryThingCRms.postman_collection.json` into Postman (`baseUrl` = `http://localhost:8080`).

## 7. How to test

```bash
./mvnw -B verify      # needs Docker running (Testcontainers starts postgres:16-alpine)
```

| Test class | What it proves |
|------------|----------------|
| `LeadServiceTest` | page/size limits, email/status normalisation, duplicate email (any case) / phone / id -> `DuplicateLeadException`, missing id, 404 cases, unknown status rejected before any DB call, summary counts |
| `LeadControllerTest` | HTTP contract: 201 on create, 400 with every field error, 409 / 404 as ProblemDetail, `version` hidden from JSON, missing `?status` -> 400 |
| `LeadApiIntegrationTest.fullLeadLifecycle` | create -> read -> search -> PUT -> PATCH -> count -> summary -> delete against real PostgreSQL |
| `LeadApiIntegrationTest.duplicateEmailOrPhoneOrIdReturns409` | duplicate protection through the API |
| `LeadApiIntegrationTest.databaseUniqueConstraintRejectsDuplicateEvenWithoutServiceCheck` | the unique constraint really exists in the DB |
| `LeadApiIntegrationTest.statusIndexAndUniqueConstraintsExistInTheDatabase` | `idx_leads_status`, `uk_leads_email`, `uk_leads_phone` really exist in PostgreSQL |
| `LeadApiIntegrationTest.concurrentCreatesWithSameEmailProduceExactlyOneLead` | race condition: 8 parallel creates -> 1 x 201, 7 x 409 |
| `LeadApiIntegrationTest.pagingReturnsLeadsSortedByNameAcrossPages` | paging order, totals, 400 for a too-large page size |
| `LeadApiIntegrationTest.deleteByStatusRemovesOnlyThatStatus` | bulk delete count |
| `EveryThingCRmsApplicationTests` | the Spring context starts with a real DB |
| `UserServiceTest`, `HelloControllerTest` | practice users API |

CI (`.github/workflows/ci.yml`) runs the same `./mvnw -B verify` on every push to `main` and every pull request.

## 8. Not implemented / known limits

- No authentication or authorization; anyone who can reach the API can change data.
- `GET /leads` and the search endpoints return all matches; only `GET /leads/page` is paged (offset paging).
- Name search uses `LIKE '%keyword%'` (table scan); a trigram index (`pg_trgm`) would be needed for large tables.
- Optimistic locking does not use a client-sent version (no `If-Match`/ETag), so it cannot detect
  "edited an old copy" across two separate requests.
- No `Idempotency-Key` support: a retried create gets 409, not the original response.
- Schema is managed by Hibernate `ddl-auto: update`, not by Flyway/Liquibase migrations.
- Hard deletes, no audit history of who changed a lead.
- The users practice API is in memory only and its duplicate check is not atomic.

See `docs/INTERVIEW-NOTES.md` for short Q&A answers.
