# AI Working Journal

A running log of how AI tooling was used on this build: what I asked for, what I
accepted, what I challenged, and what I overrode. Unpolished by design — entries are
appended as work happens, not written up afterwards.

Tooling: Claude (Claude Code) as the primary coding interface.

> **Note to myself before submitting:** every entry below needs to be something I can
> stand behind in the walkthrough. Where the reasoning recorded here is the model's
> rather than mine, I either agree with it on its merits or I change the code.

---

## 2026-12-01

### 1. Reading the brief
**Asked:** scan the assessment document first, before proposing anything.
**Accepted:** the summary of requirements, deliverables and constraints.
**Note:** I read the document myself against the summary rather than taking it on
trust. The two things the summary surfaced that I would have under-weighted: the
commit history and the AI journal are *graded artifacts*, so they have to be real
from the first commit rather than reconstructed at the end.

### 2. Plan before code
**Asked:** draft a scoping and architecture plan for sign-off before writing anything.
**Accepted:** the overall shape — modular monolith, REST for commands, Kafka for
projections, backend-owned contract.
**Challenged:** I required the plan to carry an explicit cut list with a reason per
item, and to justify the Kafka boundary rather than include Kafka because the brief
mentions it. An unexplained omission reads as an oversight; a decorative broker reads
worse. Result: [docs/architecture-plan.md](docs/architecture-plan.md) §8, and §4.

### 3. Backend language — **overrode the model**
The model recommended C#/.NET, on scaffold speed.
**Overrode:** Java/Spring Boot. The brief says the panel will probe anything I cannot
defend, so the deciding factor is which stack I can defend line by line, not which one
generates faster. Recorded as [ADR 0004](docs/adr/0004-java-spring-boot.md).

### 4. No Maven or Gradle on this machine
**Accepted:** scaffolding from Spring Initializr, which ships a committed Maven
wrapper, so a reviewer needs no global Maven install either.
**Hit a real problem:** the wrapper's `curl` download failed with a Windows
certificate-revocation error (`CRYPT_E_NO_REVOCATION_CHECK`). Worked around by forcing
the wrapper's Java-based download path for the one bootstrap run — Java uses its own
trust store and does not attempt a CRL lookup.
**Deliberately did not** edit the committed `mvnw` to add `--ssl-revoke-best-effort`:
that would push a local machine's TLS quirk into the repository, where it would weaken
the download path for everyone who clones it. The workaround stays an environment
variable on one command.

### 5. Generated metadata was wrong — **challenged and verified**
Initializr advertised Spring Boot `4.2.0.RELEASE` as its default. That version does not
exist in Maven Central, and the first build died on an unresolvable parent POM. The
`.RELEASE` suffix has not been Spring's convention since 1.x, which was the tell.
**Did not** retry or downgrade blindly. Queried Central's own
`maven-metadata.xml` for `spring-boot-starter-parent`, confirmed `4.2.0` is the real
current release, confirmed from the parent POM that it still baselines Java 17 (the JDK
installed here), and verified each Boot 4 starter artifact name resolves before
rewriting the POM — Boot 4 renamed `spring-boot-starter-web` to
`spring-boot-starter-webmvc` and split the test starters per feature.
**Lesson I want to keep:** when a generator and a registry disagree, the registry wins.

### 6. No Lombok
**Decision, against the default instinct to add it.** Every line in this repository has
to be defensible on demand, and "the annotation processor generates it" is a weaker
answer than a visible constructor. The cost is some verbosity in two classes. Records
cover the value objects, so the verbosity is contained.

### 7. The state machine is the only place lifecycle rules live
**Considered and rejected:** a defensive re-check inside `Claim.assess()` for
outstanding information. It is unreachable — a claim waiting on the claimant is in
`INFO_REQUESTED`, and the lifecycle table does not permit `ASSESS` from there. Two
copies of one rule is how state machines rot, and dead code invites a question I would
have no good answer to. Left a comment in `assess()` explaining why there is no check,
so the absence reads as a decision rather than an oversight.
I kept the one guard that *is* reachable: `provideInformation()` failing loudly if the
status says `INFO_REQUESTED` but no open request exists, because that combination would
be a genuine bug in the aggregate.

### 8. Tests assert properties, not the transition table — **overrode my first plan**
My first instinct was a parameterised test enumerating every (status, action) pair
against an expected table. That only proves the table equals a copy of itself, and it
breaks on every legitimate change.
**Replaced with** property tests over the whole enum: terminal claims allow no action,
every open claim can be withdrawn, a decision is only reachable from `ASSESSED`, no
transition escapes a terminal state. These still fail if someone adds a transition that
breaks a business rule, which is the point. See `ClaimLifecycleTest`.
Also added "a rejected command leaves the claim unchanged" assertions, because
validating *after* mutating is the kind of bug that passes a happy-path test suite.

### 9. The brief itself is not committed
Added `*.docx` to `.gitignore`. The assessment document is Chubb material and the
disclaimer forbids including their material in the submission — which includes
committing it to the repository I am handing over.

### 10. Deleted the generated context test
Initializr's `ClaimsPlatformApplicationTests` does a full `@SpringBootTest`, which needs
a live database and broker and so fails on a fresh clone. Removed rather than left
failing or annotated `@Disabled`. A real context test goes back in when there is
infrastructure for it to start against.

---

## 2026-12-01 — persistence and the REST surface

### 11. The event log *is* the outbox — **changed the model's first suggestion**
The default suggestion was a separate `outbox_message` table alongside `claim_event`.
I pushed back: the event log already has to be written in the same transaction as the
state change, so a second table means writing the same fact twice and then owning the
question of what happens when one insert succeeds and the other does not.
**Decided:** one table, plus a `published_at` column that is null until the message
reaches Kafka, and a *partial* index (`where published_at is null`) so the drainer's
query stays proportional to the backlog rather than to the whole claim history.
The cost I accepted: publishing state now lives on an audit table, which is a real
smell. I think it is the better trade at this size and I can argue both sides.

### 12. `open-in-view` off, and the ugly consequence I kept visible
Turned Spring's `open-in-view` off, because leaving a database session open for the
whole request hides lazy-loading mistakes until they are production N+1 problems.
That immediately broke DTO mapping outside the transaction. The tempting fixes were
both wrong: turning the setting back on, or fetch-joining both collections in one
query, which is the `MultipleBagFetchException` trap.
**What I did:** the service touches both collections before returning, in one documented
helper, so an aggregate leaves the application layer complete instead of half-loaded.
I left a comment saying the cleaner answer is to map to the response type inside the
transaction. This is the weakest code in the slice and I would rather say so than hide
it behind a clever-looking fetch strategy I cannot defend.

### 13. `allowedActions` is computed on the server and sent to the client
The frontend renders the buttons the API says are available instead of re-implementing
the state machine in TypeScript. One definition of what can be done to a claim, and it
is the same one the server enforces. It also means the 409 response can list the
actions that *would* have been legal, so a client that raced can recover without
guessing.

### 14. Status-code mapping, argued rather than defaulted
- **409, not 400, for an illegal transition.** The request was well-formed; the claim's
  state is what makes it impossible.
- **404, never 403, for someone else's claim.** Distinguishing them confirms that a
  reference exists to a caller with no right to know.
- **409 for an optimistic-lock failure.** Two officers acted on one claim; the second
  should reload and decide. That is what a conflict means.
- **400 for a domain `IllegalArgumentException`,** so a rule only the aggregate knows
  still produces a sensible status instead of a 500.

### 15. Flattened the claimant into columns — **accepted a compromise knowingly**
`Claimant` is a record, and a record cannot be a classic JPA embeddable. The options
were a mutable embeddable class existing purely to satisfy the mapper, or three columns
on the claim with the record rebuilt on read. Took the columns. The value object still
guards construction at the boundary; only the storage is flat.

### 16. Stubbed identity, deliberately confined to one class
Identity comes from `X-User-Id` and `X-User-Role` headers, which means anyone can claim
to be anyone. That is fine for a demo and unacceptable in production, so it is isolated
in a single argument resolver: every controller and service takes an `Actor` and none of
them touches a header. Replacing the stub with JWT validation is a change to one file.
The alternative — reading headers in each controller — would have spread the stub across
the codebase and made the real thing a rewrite.

### 17. An officer assigns to themselves, not to a named officer in the body
The officer id comes from the request identity rather than the payload, so one officer
cannot quietly push work onto another. Reassignment by a manager is a real need and is
on the cut list, not in the code.

### 18. Idempotency on submission, enforced in two places
A client that retries after a timeout sends the same `Idempotency-Key` and gets the
original claim back. The service checks it, and a partial unique index enforces it,
because a uniqueness rule that exists only in application code is a race waiting to
happen.

### 19a. The lazy-loading fix was wrong, and only running it showed that
Entry 12 says I handled the `open-in-view` consequence "in one documented helper". That
was wrong, and I want the record to say so.

There are **two** exits from the application layer, not one. I had covered
load-by-reference and missed the idempotent-replay branch of `submit()`, which returns a
claim loaded by its idempotency key. Serialising that claim threw
`LazyInitializationException` and the second submission returned **HTTP 500**.

It did not corrupt anything — the unique index still prevented a duplicate claim, so the
system failed safe — but the behaviour the README advertises was broken.

Found by writing a throwaway check that posted the same `Idempotency-Key` twice. The
smoke test had not caught it because it generates a fresh key per run, so the retry path
was never exercised. Fixed by funnelling every exit through one `initialised()` method
and saying so in its Javadoc.

**Two lessons I want to keep.** First: "I put it in one place" is a claim worth checking
rather than asserting — I believed it and it was false. Second: a happy-path smoke test
proves the happy path. The paths worth testing are the ones a user only hits when
something has already gone wrong, and those are exactly the ones a demo never visits.

### 19b. Money goes over the wire as a JSON number — noted, not settled
Verified the serialisation: `"reserveAmount":25000.00`, so the scale survives Jackson.
But a JSON number becomes a double in JavaScript, and "money as a float somewhere in the
stack" is a conversation I would rather have deliberately than be caught by. At two
decimal places and realistic claim values it is nowhere near the precision limit, so it
is safe here and I can show why.

The safer convention is to serialise money as a string and parse it explicitly in the
client. I have not changed it: it touches every response and the frontend does not exist
yet to parse it. Recorded as an open decision rather than left as an accident.

### 19. Trusted an exit code I should not have — caught it
Started Postgres with `docker compose up -d | tail`, saw exit 0, and reported the
container as running. It was not: the Docker daemon was not even started, and the pipe
through `tail` had replaced compose's exit code with `tail`'s. Noticed when the next
`docker ps` failed.
**Lesson:** in a pipeline, `$?` is the last command's status. Check the output, not the
exit code, or set `pipefail`. Worth recording because it is exactly the kind of thing
that makes a demo fall over in front of a panel.

### 20. The commit history is a retrospective slicing, and says so
The code was built in slices, but it was all committed in one sitting at the end
rather than slice by slice as the work happened. So the history reflects the real
build *order* — plan, scaffold, domain, decisions, persistence and REST,
documentation — but every commit carries the same day's timestamp, and each file
appears once, in its final form.

I would rather state that than let six tidy commits imply a discipline I did not
have. It costs one thing concretely: the lazy-loading bug in entry 19a cannot be its
own fix commit, because the broken version was never committed. The fix sits in the
same commit as the code it fixes, and the journal carries the story instead.

**What I would do differently:** commit at the end of each verified slice. I read in
the brief on the first pass that the history is a graded artifact, and recorded that
in entry 1 — so this is a process failure I spotted late, not one the clock can
explain away.

---

## 2026-12-01 - the Kafka boundary and the read model

### 21. What goes on the topic, decided deliberately
The easy thing is to publish the `ClaimEvent` entity. I did not, and the reasons are
worth stating because this is the decision the brief actually asks about.

- **The message is a record in `shared.events`, not the entity.** A consumer that
  deserialises the producer's entity is coupled to the producer's storage, so a column
  rename becomes a multi-service deploy. The contract lives in `shared` and neither side
  depends on the other.
- **Statuses, types and markets travel as strings.** Publishing the enums lets consumers
  bind to them, and then renaming a constant breaks something else. Currency is resolved
  by the producer so a consumer never needs the `Market` enum to know what the number
  means.
- **Mutable state comes from the event; only immutable attributes ride along.**
  `toStatus`, `amount` and `actorId` are facts about the event and true forever.
  `reference`, `market`, `productLine` and `reportedAt` cannot change after submission,
  so attaching them at publication time is safe. Attaching the claim's *current* reserve
  would not be: the drainer runs after the fact, so the message for event 3 could carry
  state as at event 5, and a projection built on that is only accidentally right. This is
  the subtlety I am most pleased to have caught before writing the projector rather than
  after.
- **`claimOpen` is published rather than inferred.** Every read model needs to know
  whether a claim still counts. If consumers each derived it from the status string, the
  day a new terminal status is added every one of those copies is wrong and the exposure
  figure is quietly overstated.
- **The claimant's name, email and the free-text `detail` are deliberately not
  published.** The read models do not need them, and a topic is retained, replicated and
  replayed into places harder to audit than a database.

### 22. At-least-once, and letting one column pay for it
The drainer cannot make the Kafka send and the `published_at` update atomic, so after a
crash it republishes. The textbook response is to reach for exactly-once; the cheaper and
more honest one is to make the consumer not care.

The write side already numbers each claim's events monotonically, so the projection
stores the last sequence number it applied and ignores anything at or below it. One
integer column, and at-least-once delivery stops being a problem anywhere else - no
deduplication store, no processed-message table, no transactions spanning Postgres and
Kafka. Keying the topic by claim id is what makes it sound, because it puts a claim's
whole history in one partition and makes ordering a property of the transport.

Ten tests cover it, including the two cases I would be asked about: the same message
twice, and an earlier sequence number arriving after a later one.

### 23. The bug: my own idempotent consumer hid a broken producer
This is the entry I would want read.

After building the slice I ran it, and everything I checked looked right. The dashboard
returned sensible figures, `claim_summary` held eight correct rows with correct statuses,
reserves and sequence numbers, and the smoke test passed end to end.

Then I looked at the outbox instead of the output: **0 events published, 28 unpublished**
- while messages were demonstrably on the topic. The drainer was republishing every event
every second. The topic held **2,289 messages for 28 real events**, and the projector's
sequence guard was silently absorbing all of it. The feature I had just written to
tolerate duplicates was concealing the fact that I was generating thousands of them.

The cause: `OutboxDrainer` scheduled itself, and the scheduled method called the
transactional one beside it. That is a self-invocation - it does not pass through the
Spring proxy, so `@Transactional` never applied. The bulk update that marks events
published failed every second with "no active transaction", and my own `catch` logged it
at a level nobody was reading. 99 of those in the log.

Fixed by moving the timer to `OutboxSchedule`, a separate bean, so the call crosses a
proxy boundary and the annotation does something.

Verified properly this time: 0 drain failures, 35 of 35 events published, the topic
watermark unchanged across six seconds, and a fresh smoke run adding **exactly 7 messages
for exactly 7 new events**.

**Three lessons.** First, Spring's proxy model is the oldest trap in the framework and I
still walked into it - self-invocation defeats every `@Transactional`, `@Cacheable` and
`@Async` annotation in the codebase. Second, a `catch` that logs is a decision to hide a
failure unless somebody reads the log, and I wrote the catch *and* the comment claiming
it was for robustness. Third and worst: **I verified the output, not the mechanism.**
Every user-visible surface was correct, which is exactly why it took looking at a column
nobody renders to find it. An idempotent consumer makes a broken producer invisible, so
the producer needs its own check - which is now a line in the smoke test asserting the
outbox drains to zero.

### 24. My regression guard only worked on an empty database
Entry 19a added a retry check to the smoke test. On the second ever run it failed:
`expected exactly 1 claim, found 2`. The application was fine. My test hard-coded one
claimant address and asserted that claimant had exactly one claim, which is true only
until the test has run once.

So the guard I added to stop a bug recurring was itself only correct on a clean database.
Fixed by generating the address per run. Worth recording because it is the same mistake in
a different coat: I asserted something about the world rather than about the run, and did
not notice until the world changed.

### 25. Time, and what the clock cost
Roughly 3h50m of work at the point the backend slices finished, against a 2-3h target and
a 5h cap - over target, inside the cap. I narrowed this slice deliberately rather than
spend it: outbox, broker, projector and one dashboard endpoint went in; the officer queue
view, ageing and SLA buckets, and a dead-letter topic went onto the cut list with reasons.

That was the right call and I would make it again, but the honest accounting is that the
toolchain cost me a lot of it - a non-existent framework version from the generator, a TLS
revocation quirk, a Docker daemon that would not start. None of that produced any code,
all of it was real engineering time, and I am counting it.
