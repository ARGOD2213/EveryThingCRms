# EveryThingCRms - interview notes

Short answers, all taken from the code. Class and test names match the repository.

**Q: Walk me through a request.**
`POST /leads/auto` -> `LeadController.createLeadWithAutoId()` (validates `LeadRequest` with `@Valid`)
-> `LeadService.createLeadWithAutoId()` (UUID id, lower-case email, upper-case status, duplicate
checks) -> `LeadRepository.saveAndFlush()` -> INSERT into `leads` -> 201. Any exception goes to
`GlobalExceptionHandler`, which returns ProblemDetail JSON.

**Q: How do you stop duplicate leads?**
Two layers. (1) `LeadService` calls `existsByEmail` / `existsByPhone` (and `existsById` for
`POST /leads`) and throws `DuplicateLeadException` -> 409 with a clear message. (2) The `leads`
table has unique constraints `uk_leads_email` and `uk_leads_phone` plus the primary key. Layer 1 is
for a nice message; layer 2 is the real guarantee.

**Q: Why is the service check not enough?**
It is "check then act". Two requests can both run `existsByEmail` before either inserts, both see
"false", both insert. Only the database can make that atomic. The second INSERT fails with
`DataIntegrityViolationException`, mapped to 409 in `GlobalExceptionHandler.handleConstraintViolation`.
Proven by `LeadApiIntegrationTest.concurrentCreatesWithSameEmailProduceExactlyOneLead`.

**Q: Is email uniqueness case-insensitive?**
Yes, because `LeadService.normalizeEmail` lower-cases before saving and before searching, so the
plain unique constraint works on the normalised value.

**Q: What about two updates of the same lead at the same time?**
`Lead.version` is a `@Version` column (optimistic locking). Hibernate adds `WHERE version = ?` to
the UPDATE; if someone else changed the row first, 0 rows match and
`ObjectOptimisticLockingFailureException` -> 409 (`handleOptimisticLock`). Limitation: the client
does not send the version, so it only protects the read-and-write inside one request.

**Q: Why optimistic and not pessimistic locking?**
Lead edits rarely collide. Optimistic locking takes no row locks and costs nothing when there is no
conflict. Pessimistic (`SELECT ... FOR UPDATE`) would block other requests and is better only for
hot rows such as stock counters.

**Q: Where are the transactions?**
On every public `LeadService` method (`@Transactional`, reads with `readOnly = true`). If anything
fails inside a write method, the whole method rolls back. `deleteLeadsByStatus` deletes all matching
rows or none.

**Q: Why `saveAndFlush` instead of `save`?**
`saveAndFlush` sends the SQL immediately, so a constraint or version conflict is thrown inside the
service method (and becomes 409) instead of later at commit.

**Q: Is create idempotent?**
Practically yes for the same person: a retry with the same email/phone (or same id on `POST /leads`)
gets 409 and no second row. There is no `Idempotency-Key`, so the retry does not get the original
201 body back.

**Q: Which endpoints are idempotent by HTTP rules?**
GET, PUT, PATCH status (same value), DELETE (second call returns 404 but the end state is the same).
POST is not, which is why the duplicate protection matters.

**Q: How is input validated?**
Body: Bean Validation annotations on `LeadRequest` (`@NotBlank`, `@Email`, `@Pattern` for phone and
status). Failures -> 400 with an `errors` map per field. Status in a URL or query parameter:
`LeadService.normalizeStatus` -> `InvalidLeadStatusException` -> 400.

**Q: Why a DTO and not the entity as the request body?**
So the client cannot set `version`, and validation rules live on the request object only. The entity
is still returned as the response for simplicity (`version` hidden with `@JsonIgnore`).

**Q: What happens if the database is down?**
The connection pool times out, the request fails with a 500, and `/actuator/health` reports `DOWN`.
There is no retry or fallback.

**Q: Why the old auto id was a bug?**
`list.size() + 1`: with leads 1 and 2, delete 1, size is 1, next id is "2" - a duplicate. Now
`POST /leads/auto` uses `UUID.randomUUID()`.

**Q: How do you test with a real database?**
Testcontainers starts `postgres:16-alpine` (`TestcontainersConfiguration`, `@ServiceConnection`).
No local DB or password is needed; GitHub Actions runners have Docker.

**Q: Security?**
None yet (honest answer). Next step would be Spring Security with JWT, roles (e.g. SALES can edit
own leads, ADMIN can delete) and an owner column on `leads` for ownership checks.

**Q: How do you page through many leads?**
`GET /leads/page?page=0&size=20` -> `LeadService.getLeadsPage()` uses `PageRequest` sorted by name and id
(id keeps the order stable). Size is limited to 100 (`MAX_PAGE_SIZE`). It is offset paging; for very
deep pages keyset paging ("where name > last seen name") would be faster.

**Q: How would you scale it?**
The app is stateless, so run more instances behind a load balancer; the database is the shared
state. Move clients to the paged endpoint and add a trigram/full-text index for name search before the table gets big
(`status` already has `idx_leads_status`).
