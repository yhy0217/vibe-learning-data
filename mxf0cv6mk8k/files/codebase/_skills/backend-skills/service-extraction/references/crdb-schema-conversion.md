# Converting a MySQL table to a CRDB schema

One table, one migration file, one PR. The change is **additive only**: you create a new CRDB
`CREATE TABLE`, and you never `ALTER` the MySQL table. Any MySQL/CRDB divergence the conversion
surfaces is either resolved query-side or documented as latent — it is not fixed by editing MySQL.

The diff will be a single new `.sqm` file. Almost all the review value lives in the PR
description, so treat writing it as part of the task, not paperwork after it.

## Step 0: classify the table before you translate anything

The replication topology determines what columns the CRDB table needs, whether replication
sequencing matters, and what "correct" even means. Get this wrong and the rest is wasted. Find
every entity that maps the table:

```bash
rg -l '@Table\(name = "<table>"\)' --glob '!**/build/**'
```

**Do not stop at the first hit.** A table is often mapped by more than one entity, in more than
one service, and each may map a different subset of the columns. Missing one makes every
liveness judgement in step 3 unreliable. Note also that the entity class name frequently does not
match the table name, so confirm by the `@Table` annotation and never by guessing a class name
from the table.

Then sort the table into exactly one of three categories.

### A. Monolith-owned, replicated _into_ the service (read-only)

The service's entity is a `*ReplicatedView` carrying `@EntityListeners(ReadOnlyEntity::class)`.
The monolith writes; the service only reads.

The table still needs its own physical CRDB table — once the service serves reads off CRDB, the
replicated copy has to live somewhere. This is routine, not exotic. Confirm it for your table by
checking whether other extracted services already carry their own copy:

```bash
rg -l 'CREATE TABLE <table> \(' --glob '**/db/migration/**/*.sqm'
```

Hits in other services' migration directories are precedent — read the closest one before
deciding how much of the table to mirror.

Do **not** add writer-side machinery. The open question on these is how much of a wide monolith
table to carry; decide from what the view maps plus what the replication path writes, state your
choice in the PR, and let the reviewer confirm.

### B. Service-owned (the writer moved, or is moving)

The service's entity implements a `*MigratingReplicatedEntity` interface, and a writeable entity
for the table lives in a `*-migrating` module — either signal puts the table in this category. The
service writes and the row replicates back to the monolith. This is the category where `token` /
`source_version` / `is_deleted` decisions actually bite — see step 5.

### C. Per-service framework table

The entity lives in a shared `core-*` module rather than any service's persistence module, and
**every service owns its own physical copy** of the table. A service scaffolded from a baseline
got these for free; one extracted incrementally needs hand-written migrations for them.

These frameworks often do not replicate at all — they route each row to whichever database the
transaction committed to and replay that choice on read, so nothing crosses over. Confirm it
before making any claim about replication ordering, by reading the callers of the entity class
from step 0:

```bash
rg -l '<EntityClassName>' --glob '!**/build/**' --glob '!**/test/**'
```

The question is narrow: what decides the target database on write, and does the reader rediscover
that choice or assume a default? Where the choice is recorded and replayed, no sequencing caveat
applies and a column present in MySQL but absent in CRDB cannot desynchronise anything.

## Step 1: find the _effective_ current MySQL schema

The baseline is not necessarily the current schema, and **the baseline file itself gets re-cut** —
do not hardcode its name from a previous ticket. Locate it:

```bash
ls backend/backend-database/src/main/resources/db/migration/com/faire/backend/ | grep baseline
```

Pull the `CREATE TABLE` block out of that baseline, then fold in every post-baseline `ALTER`:

```bash
# the backticks are MySQL's identifier quoting as it appears in the baseline
rg -l 'ALTER TABLE `<table>`' backend/backend-database/src/main/resources/db/migration/com/faire/backend/
```

**Anchor on the quoting, not on a substring.** Tables in the same domain routinely share a
prefix, and a substring match silently folds a sibling table's `ALTER`s into your schema. The
trailing backtick above is what stops that. Before you trust a match list, check which sibling
names exist so you know what you were at risk of absorbing:

```bash
rg -o 'CREATE TABLE `<table>[a-z0-9_]*`' <baseline-file>
```

Take the table name from the code, not from prose. Ticket summaries and PR descriptions have
carried the wrong table name; a name that appears in no `.sqm` and no `@Table` annotation is a
typo, not a table. Verify it exists in the baseline before you build anything on it.

## Step 2: generate the DDL, do not hand-write it

```bash
bazel run //core/core-persistence/core-persistence-cockroachdb/core-persistence-cockroachdb-ddl-translator/src/main/kotlin:core_persistence_cockroachdb_ddl_translator_bin -- -i <scratch-in-dir> -o <scratch-out-dir> -d
```

`-i` must be a **directory**, not a file. `-d` is a dry run to stdout. `-v` is verify mode: it
diffs your final `.sqm` against what the tool would produce — run it at the end and expect only
deliberate differences (house-style formatting, folded `ALTER`s, renames, and anything you
intentionally dropped).

The translator emits a `REVIEWER ATTENTION` findings list. Resolve every finding, and heed the
tool's own warning that _"a clean finding list is not a clean schema."_ An empty findings list is
not evidence of anything — hand-check redundant leftmost-prefix indexes, composite-PK
co-location, `TIMESTAMPTZ` leaking in from MOLT, and `Id.generate()` in the entity's factory, and
say in the PR what you checked by hand.

**The MySQL table is the specification, not the translator's output.** The tool will suggest
things that are wrong for your table — it proposes promoting a non-unique key to `UNIQUE`, which
would make CRDB reject inserts MySQL accepts today.

## Step 3: take a census of every column and every index

This is where conversions go wrong in review, and it is cheap to do up front.

**Columns.** For each column in the MySQL table, check whether _any_ entity from step 0 maps it
and whether anything in the repo references it:

```bash
rg '<column_name>' --glob '!**/build/**'
```

A column mapped nowhere and referenced nowhere should be **left out** of the CRDB table, with the
evidence in the PR. This is the most common review finding on these conversions. The columns most
likely to be dead are legacy foreign keys superseded by a token column and counters nothing
increments, so give those a second look. Check before copying.

Two carve-outs:

- A column in a `UNIQUE` index is never dropped, however dead it looks (see below).
- A column MySQL physically has but the entity marks `@Transient` (commonly `source_version`) is
  still carried — you are translating the physical schema, not the Hibernate mapping.

**Indexes.** Justify each one against a real query. Find the query that would use it and cite it
at `file:line` in the PR. An index with no query behind it should be dropped rather than carried
over — a redundant index costs write throughput forever.

**Never drop a `UNIQUE` index just because nothing reads it.** It is a constraint MySQL enforces
today, not an access path. Dropping it lets CRDB accept rows MySQL would reject, which diverges
the two databases under dual-write. Uniqueness is the one property where "unused" is irrelevant.

For a pure join table with no owning entity, the indexes are justified by the Hibernate
`@JoinTable` / `@OneToMany` mapping that loads the collection, not by any `*Queries` class. Say
so explicitly rather than reporting "no query found".

## Step 4: create the file and reformat to house style

```bash
python3 scripts/create_migration.py <service>
# -> <service>/src/main/resources/db/migration/com/faire/<service>/vYYYYMMDDHHMM__<service>.sqm
```

**One table per `.sqm`.** Never append to an existing migration.

The version must be **unique across every in-flight branch**, not merely later than what is on
`main`. With several conversions open at once, the versions that will land are spread across
unmerged branches, so listing the migration directory is necessary but not sufficient:

```bash
ls <service>/src/main/resources/db/migration/com/faire/<service>/   # what is already on main
gh pr list --state open --search 'CRDB schema' --json number,title,headRefName
```

Then read the migration filename off each open PR that touches the same service
(`gh pr view <n> --json files --jq '.files[].path'`) and pick a version none of them uses. If you
are dispatching several conversions at once, assign each one its exact version up front rather
than letting each pick its own from the clock — two agents starting in the same minute will
otherwise collide. Versions are explicitly allowed to merge **out of order**: Goose does not
require monotonicity. Uniqueness is the only property that matters, so do not serialise your work
waiting for an earlier migration to land.

Raw translator output uses `"quoted"` identifiers and lowercase `varchar (32)` with a space; the
committed files do not. Match the existing files in the service's migration directory:

- unquoted identifiers
- uppercase types, no space before the paren: `VARCHAR(32)`, `INT8`, `TIMESTAMP(0)`, `BOOL`
- explicit `NULL` / `NOT NULL` on every column
- `CONSTRAINT <table>_pkey PRIMARY KEY (<col> ASC)`
- inline `INDEX name (col ASC)` / `UNIQUE INDEX name (a ASC, b ASC)`

**A 4-byte MySQL `int` must become `INT4`, not a bare `INT`.** CRDB's `default_int_size` is 8, so
a bare `INT` is silently widened to 8 bytes and then _reported back to you as `INT8`_ — meaning
`SHOW CREATE TABLE` will not reveal the mistake. Confirm real storage width against the running
engine instead, where `attlen` is `4` for `INT4` and `8` for `INT8`:

```sql
SELECT attname, attlen FROM pg_catalog.pg_attribute
WHERE attrelid = '<table>'::regclass AND attnum > 0;
```

## Step 5: resolve the findings that hit nearly every table

**`on-update-timestamp`.** MySQL's `ON UPDATE CURRENT_TIMESTAMP` is stripped on CRDB by
convention. That is safe _if_ the entity extends `DbTimestampedEntity`, because Hibernate's
`UpdateTimestampListener` sets `updated_at` on write. Verify per table and say so. Note the
finding sometimes does not fire at all because the source DDL never had the clause — check the
baseline text directly rather than inferring from an empty findings list.

**`timestamp-precision`.** A MySQL `timestamp(6)` column is usually translated to a lower CRDB
precision. This is the one finding that is **lossy** rather than cosmetic, so do not wave it
through in bulk just because the translator proposed it uniformly. Confirm two things: that the
entity's field type cannot carry more precision than the target anyway, and that the precision
you pick matches what sibling tables already converted in the same service use — an inconsistent
precision across one service's tables is its own bug. If anything orders or deduplicates rows on
one of these columns, sub-millisecond ties become possible where they were not before; say so in
the PR rather than treating it as a type mapping.

**`ci-collation-removed`.** MySQL `utf8mb4_general_ci` is case-insensitive; CRDB uncollated is
case-sensitive. Audit access paths per flagged column before doing anything:

1. Does any `*Queries` class filter on it? If **no** → no work. Note the latent divergence in the
   PR and move on.
2. Is it part of a **`UNIQUE` index**? This is the one combination that can actually diverge data
   during dual-write — MySQL CI can treat two values differing only in case as duplicates while
   CRDB treats them as distinct, so MySQL rejects an insert CRDB accepts. **Stop and escalate**:
   gather the evidence (every write path, whether any of them can produce variable case) and put
   it in the PR as an open question rather than deciding it yourself.
3. Filtered but not unique-indexed → where casing is deterministic (enum-backed
   `@Enumerated(EnumType.STRING)` columns, normalized data, `Token.generate()` values) the CRDB
   default is fine. Where it genuinely is not, replace the `addEq` in the Yawn query with
   `addMigratingEqIgnoreCase(session, column, value)`. Add a CRDB expression index on
   `lower(column)` only if that predicate has to lead the lookup.

Collation affects comparison, not stored bytes, so replication is unaffected either way.

**`timestamp-leading-index`.** An index leading with a timestamp or datetime column trips the
`IndexesStartWithAllowedColumnTypes` validator. **Prefer dropping it** — most of these have no
query behind them, and a time-leading index is the range-hotspot pattern the finding exists to
warn about. If you keep it, register an `IndexesStartWithAllowedColumnTypesSuppression`, cite in
the PR the specific query that uses it at `file:line`, and show that the query filters on the
indexed column alone. If a composite index could serve the query instead, the standalone index is
redundant and should be dropped rather than suppressed.

**`auto-increment-removed`.** Normally fine because the entity's factory calls `Id.generate()`
before `session.save` — confirm that, do not assume it. Where there is genuinely no entity and no
factory (a pure join table Hibernate inserts directly), the standard fix does not apply; use the
translator's `--transform-auto-inc` to get `DEFAULT unique_rowid()`, which requires a
`NoAutoIncrementColumnsSuppression`. Flag that as a deliberate, documented deviation.

**Replication columns.** These vary by entity, so read the entity rather than pattern-matching
from a table you converted earlier:

- An id-keyed entity with soft delete persists `token`, `source_version` and `is_deleted` as real
  `@Column`s → the CRDB DDL needs them.
- A token-keyed entity often declares `sourceVersion` as `@Transient` and has no `isDeleted` → no
  extra columns.

Mirror what the entity and MySQL actually have. Never add one speculatively.

## Step 6: verify against live engines, not by reading DDL

Reading two DDL blocks side by side reliably misses width, nullability and default differences.
Build the comparison from running databases.

This step needs Docker, which is **not available in every environment** — some cloud agent VMs
run no dependency containers at all. Check first (`docker ps`). Where Docker is unavailable, lean
on the step 7 component tests, which start the engines in-process, and say so when you report the
work rather than quietly skipping the comparison.

Where Docker is available there is no `docker compose` on the agent runner, so use `docker run`.
Take the engine versions from `docker/compose/dependencies/docker-compose.yml` rather than
hardcoding them:

```bash
grep -E 'image:.*(cockroach|mysql)' docker/compose/dependencies/docker-compose.yml
docker run -d --name crdb-verify -p 26257:26257 cockroachdb/cockroach:<version> start-single-node --insecure
docker exec -i crdb-verify ./cockroach sql --insecure -e "CREATE DATABASE <service>;"
docker cp <your-file>.sqm crdb-verify:/tmp/t.sqm
docker exec crdb-verify ./cockroach sql --insecure --database=<service> -f /tmp/t.sqm
docker exec crdb-verify ./cockroach sql --insecure --database=<service> -e "SHOW CREATE TABLE <table>;"
docker rm -f crdb-verify
```

Confirm `SHOW CREATE TABLE` round-trips near-identically to your file; that round-trip is the
signal your formatting is right. CRDB annotates every default literal with its type on the way
back out (`current_timestamp():::TIMESTAMP`, `0:::INT8`, and the equivalent for string defaults) —
that is display convention, not a schema difference, so do not "fix" it. Apply the folded MySQL
DDL to the pinned MySQL version the same way and compare column-for-column and index-for-index via
`information_schema` / `pg_catalog`.

Remove the containers afterwards and confirm they are gone (`docker ps -a`).

One reporting artifact to expect: CRDB's `information_schema.statistics` lists every column under
`<table>_pkey` at ascending `seq_in_index`, because the primary index _is_ the row storage. That
is not a composite primary key; `SHOW CREATE TABLE` will confirm the real one.

## Step 7: run the schema-validator component tests

These apply every migration under the service's `db/migration/com/faire/<service>` path and run
the CRDB schema validators against the resulting live schema. They are the real gate — the DDL
compiling proves nothing.

Find them rather than trusting a list from a previous ticket, since they move:

```bash
rg -l 'db/migration/com/faire/<service>' --glob '**/componentTest/**'
```

If you register a validator suppression, register it in **every** test that applies the migration
path, not just the one you happened to open.

Builds and tests run through **Bazel** (see `run-bazel`).

**Run every bazel command in the foreground and do not end your turn while one is outstanding.**
Two things both count as violations and both lose the work: backgrounding a bazel command, and
starting one under a background monitor and then yielding to wait for its notification. The second
is the more common mistake because it feels like waiting rather than abandoning. Never report a
result you did not observe; if you lose sight of a run, re-run it — bazel serves a cached result
instantly if it already finished, so re-running costs nothing. If bazel appears to hang on a lock,
follow the lock-contention procedure in `AGENTS.md` (inspect the owner, report it, never kill it).

Test-harness gotcha: any test that runs MySQL Flyway **must** scope the path, or Flyway picks the
CRDB `CREATE TABLE`s off the service jar and fails applying them to MySQL:

```kotlin
.withMigrationResourcePath("db/migration/com/faire/backend")
```

Existing tests already do this, so adding a table needs no test change — but any **new**
`FairePersistenceTestRule` test will break without it.

## Step 8: write the PR description as the actual deliverable

The diff shows one new table, so the description is the only place a reviewer can see what
changed. **Write it by exception.** The reviewer's question is not "what is in this table" — the
DDL blocks answer that — it is "where did you depart from a mechanical translation, and why".
Every line should carry a decision, a divergence or a piece of evidence. A row that says a
`VARCHAR(64)` became a `VARCHAR(64)` costs the reviewer attention and buys nothing.

Three rules keep it short:

- **Collapse repeated transformations into one row.** If ten columns all went `timestamp(6)` →
  `TIMESTAMP(3)` for the same reason, that is one row naming the ten columns, not ten rows.
- **Summarise the mechanical remainder in a sentence.** "The remaining 18 columns are 1:1 type
  mappings, not filtered, not indexed, no findings" is complete and auditable.
- **Fold collation into the column table** rather than restating the column list underneath it.
  Only columns where the collation forces a decision need their own line.

Required sections:

- **Why** — what the table is, and which of the three categories from step 0 it falls into.
- **Effective current MySQL schema** — the full `CREATE TABLE`, baseline folded with every
  post-baseline `ALTER`, citing `file:line` for the baseline block and each `ALTER`. Keep this
  one complete; it is the ground truth the rest is checked against.
- **New CRDB schema** — byte-identical to the committed `.sqm`. Also complete.
- **Columns worth a reviewer's attention** — any column that diverges in type, nullability,
  default or collation; any column you dropped, marked _(not created)_ with the evidence; any
  column carrying a translator finding; and any column where you made a judgment call. Then one
  sentence covering everything else.
- **Indexes** — for each kept index, the query that justifies it at `file:line`; for each dropped
  index, the evidence that nothing queries it. This section stays exhaustive: every index is a
  decision.
- **Delta** — everything added, dropped, renamed or reordered. State it explicitly even when the
  answer is nothing.
- **Translator findings** — how each was resolved, plus the hand-checks that produced no finding.
- **Replication columns** — what the entity actually persists and why each was added or omitted.
- **Open questions** — anything unresolved. Flag rather than deciding unilaterally, but do not
  label something a human decision when the evidence to decide it is already in hand.

Do **not** add verification or test sections. Steps 6 and 7 are gates you must clear, not
material for the description — CI reports the test results, and the reviewer is reading for
schema decisions. Report what you ran, what passed and anything you skipped when you hand the
work back, not in the PR body.

If a section would be a table with one interesting row, write the sentence instead of the table.

If you amend the DDL after review feedback, update the description in the same push. A description
that no longer matches the diff is worse than a thin one — an amended column that still appears in
the column table will be read as the current state.

## Step 9: expect the migration gates, and do not fight them

The `Migration - <service> - <version> - {staging,prerelease,production} - CockroachDB` checks
stay **red until a human approves and runs Goose**. "All required PR checks must be passing" and
"Run this migration in prerelease first" are ordering gates, not defects. `Fairely specific
requirements` stays red until approval. The order is approve → staging → prerelease → production →
merge. Base the PR on `main`.

These re-fire on every poll, so a long tail of identical red-check notifications is normal. Check
whether the _real_ build checks are green and move on; do not comment on each one.

**Prefer additive commits over force-pushing these branches.** A force-push orphans the previous
head SHA, and `dev-backend-dismiss-stale-reviews` then blows a 10-second `git cat-file` budget
looking for it — it recovers only after repeated internal retries, which can take hours. A
fast-forward push does not trigger it. If you must update a branch against a moved `main`, note
that a shallow single-branch clone has no merge base, so `git rebase origin/main` will start
replaying unrelated history and stop on someone else's conflict; cherry-pick the branch's own
commits onto `origin/main` instead.

## Scope discipline

Additive only. Do not `ALTER` the MySQL table, do not touch the baseline, do not register the
entity in the CRDB entities module as part of this PR unless it is genuinely missing, and do not
do adjacent cleanup you noticed on the way through. Never add a `@Suppress` annotation and never
edit a detekt baseline to dodge a rule.

Before starting, check whether an issue or PR already exists for the table — conversions get
tracked per-table and it is easy to duplicate one that is already in progress, or to resurrect one
that was deliberately cancelled.
