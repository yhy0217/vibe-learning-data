---
name: backwards-compat-review
description: >
  Review PRs for backwards-compatibility and mixed-version rollout risk when they modify serialized data
  contracts or cross-version boundaries: proto/rpc/client contracts, event/job payloads,
  consumer/producer schemas, cache serialization, Dynamo/DbEntity/repository/query schema changes, or
  SQL migrations that change persisted data shape. Verify additive/default/tolerant reads and writes,
  deprecation discipline, and non-blocking "Verify ..." review comments. Do not use for pure business
  logic changes unless they modify serialized data validation, UI-only changes that do not affect
  serialized contracts, internal helpers that do not touch serialization, or config changes that only
  affect runtime behavior without changing persisted schemas or cross-service contracts.
paths:
  - protos/**/*.proto
  - "**/src/main/proto/**/*.proto"
  - "**/src/main/resources/db/migration/**/*.sqm"
  - "**/src/main/kotlin/**/Db*.kt"
  - "**/src/main/kotlin/**/*Consumer.kt"
  - "**/src/main/kotlin/**/*Event*.kt"
  - "**/src/main/kotlin/**/*Job.kt"
  - "**/src/main/kotlin/**/*Cache*.kt"
  - "**/src/main/kotlin/**/*Dynamo*.kt"
  - "**/src/main/kotlin/**/*Queries.kt"
  - "**/src/main/kotlin/**/*Rpc*.kt"
  - "**/src/main/kotlin/**/RPC*.kt"
metadata:
  id: 796e0372-dc99-49a1-97b1-09a41f39fbdf
  version: 4
  product_area: INFRA
file_review_triggers:
  - "**/*.proto"
  - "**/*.sqm"
  - "**/*Cache*.kt"
  - "**/*Dynamo*.kt"
  - "**/Db*.kt"
  - "**/*Consumer.kt"
  - "**/*Producer.kt"
  - "**/*Event*.kt"
  - "**/*Job.kt"
  - "**/*Queries.kt"
  - "**/*Repository.kt"
  - "**/*Client.kt"
content_review_triggers:
  - "RedisOnlyCache|getRedisLoadingCache|RedisOnlyCacheProvider|DistributedRedisBackedCache|getWithRedisCaching|WireCache|CaffeineProvider|RegionalCaffeineBackedDataProvider"
  - "@DynamoDB(Table|Attribute|HashKey|RangeKey|IndexHashKey|IndexRangeKey|TypeConverted)"
  - "DynamoBackedDataProvider|DynamoDBMapper|AmazonDynamoDB"
  - "(class|interface)\\s+\\w*(Consumer|Producer)\\b|implements\\s+\\w*(Consumer|Producer)\\b|:\\s*\\w*(Consumer|Producer)\\b"
  - "EventProducer|EventConsumer|publish\\w*Event|dispatch\\w*Event"
  - "(extends|:)\\s*DbEntity\\b"
  - "@Column\\b|@Table\\b|@JoinColumn\\b|@(One|Many)To(One|Many)\\b"
  - "^\\+\\s*(message|enum|rpc|service)\\s+\\w+"
  - "^-\\s*(message|enum|rpc|service|optional|repeated|required)\\s+"
  - "reserved\\s+\\d+|reserved\\s+\"[^\"]+\""
  - "\\[deprecated\\s*=\\s*true\\]"
  - "ALTER\\s+TABLE|DROP\\s+(COLUMN|TABLE|INDEX)|ADD\\s+COLUMN|RENAME\\s+COLUMN"
---

# Backwards Compatibility Review Skill

## Why this skill exists

This skill prevents one specific class of bug: **a serialized payload written or sent
by one version of the backend fails to deserialize (or is silently misread) by another
version running at the same time** during a rolling deploy or rollback.

"Serialized payload crossing a version boundary" means data **at rest or in flight**:

- A DB row / column (including JPA `EnumType.STRING` enums) read by an older pod
- A cache entry (Redis/Caffeine/Wire) read by a pod on a different binary
- A queue/job/event message produced by one version and consumed by another
- A cross-**service** RPC or HTTP request/response on the wire (monolith ⇄ extracted service, or backend ⇄ independently deployed web, mobile, or partner client)

It is **not** about source-level API compatibility within a single deployable. Kotlin
method signatures, constructor params, exception types, and Guice/DI wiring are all
checked by the compiler and deployed together — they cannot drift across versions and
are out of scope here.

## Hard precondition for posting (gate)

Before writing any comment, you must be able to name all three:

1. **The serialized medium** — the exact DB column, cache key, queue/event type,
   cross-service RPC message, or HTTP request/response payload consumed by an
   _independently deployed_ client (web frontend, mobile app, partner API, or extracted service).
2. **A concrete payload or schema state that crosses a version boundary** — an existing
   stored row, a cache entry written before this deploy, an in-flight message that an
   _independently deployed_ old/new reader will consume, or (for SQL migrations) the
   table/column schema state that an older or newer pod's query will conflict with.
3. **The exact read or deserialization failure** — e.g. `EnumType.STRING` `valueOf`
   throws on an unknown value, Gson/Wire leaves a new non-null field null → NPE, a
   replicated update overwrites a stored value with null, an unknown-column SQL error,
   or a new validation rule that rejects a value an old writer could have stored.

If you cannot name all three, **do not comment.** In particular, if the only thing that
breaks is _compilation_ (callers, signatures, renames, DI, build files), this skill does
not apply — it is not a cross-version serialization risk.

## Out of scope — do NOT comment on these

These categories were repeatedly posted and rejected. They belong to other skills
(`review-logic-correctness`, `kotlin-review`, compile/CI), not here:

- **In-process Kotlin API changes** — "method signature changed, external callers will
  break", "new required parameter without a default", "removed public method without a
  deprecation period", "exception contract changed". The monolith compiles all callers
  together; these are compile-time-checked, not cross-version serialization.
- **Compilation / build / DI errors** — missing proto fields, incomplete renames,
  `BUILD.bazel` target resolution, duplicate Guice bindings, `@Singleton` injection
  "failing on old instances". CI catches these.
- **General logic / behavior changes** — reordered tie-breakers, changed filter logic,
  removed setting/XP checks, an endpoint returning empty data, "BEHAVIOR CHANGE" callouts.
  A behavior change is not a serialization incompatibility.
- **Concurrency, transactions, and cache freshness** — lock-namespace races,
  read-after-read drift across transactions, WireCache-vs-DB staleness, short-TTL
  staleness. Staleness ≠ a deserialization failure.
- **Auth / access / visibility changes** — role-annotation changes
  (`@AnyServiceAccess`→`@BackendAccess`), newly-required session tokens, new access
  enforcement. These are intentional contract changes for other reviewers to weigh.
- **Proto field-removal discipline** (`reserved` / `[deprecated = true]`) — already
  enforced by the AGENTS.md proto-compatibility rules and CI; do not re-flag. A field a
  client still reads is not exempt (Step 5).

## Do not write speculative "go verify" comments

Only flag an incompatibility that is **demonstrable from the diff**. Do not post comments
whose substance is "verify that downstream pipelines / the data warehouse / the external
API / other services can handle this" or "are there any stored events of this type?".
If you cannot show the break from the code in front of you, do not post.

## Review objective

Detect non-rollback-safe changes to **serialized payloads** (per the gate above) before
merge by verifying additive/deprecation rollout discipline.

## Review procedure

### Step 1: Identify touched contracts

- List each modified cache key/payload, persisted shape, job/event payload, and service contract touched
  by the PR.
- Review writer and reader call sites for each touched contract, including producers/consumers,
  repositories/queries, service clients, and cache serializers/deserializers.

### Step 2: Verify additive-mode safety

- Verify new fields have default values, are optional/nullable in the schema, or are read through code
  that gracefully handles absence.
- Verify old readers/consumers can deserialize payloads that include the new fields, or that the
  serialization format safely ignores unknown fields.
- Verify new readers/consumers still work when old writers omit the new fields.
- Verify no code in the same PR requires new fields to be present or non-null. Look for validation rules,
  conditional logic, database constraints, or business logic that would fail if the new fields are absent.

### Step 3: Verify deprecation-mode safety

- Verify read paths stop depending on old fields/contracts before writers stop producing them.
- Verify handling remains nullable/tolerant while old and new backend versions can coexist.
- Verify full deletion is deferred to a follow-up PR after the rollback-safety window is covered: old
  and new service versions no longer coexist, all relevant writers/readers are deployed with the tolerant
  intermediate state, and rollback would not reintroduce an incompatible version.

### Step 4: Detect unsafe combinations

- Verify the PR does not combine "introduce + depend" in one change.
- Verify the PR does not combine "deprecate + fully remove" in one change.
- Verify the PR is not mixing additive and deprecation for the same touched contract.

### Step 5: Check client usage of wire fields

When the PR reserves or stops sending a response field, or starts depending on a request field,
search `frontend`, `ios`, and `android` with `search_github_code` for both the camelCase proto name
and the snake_case JSON name (the web frontend reads snake_case). Ignore generated types under
`packages/web-api/**`.

- A client still reads a removed response field: this meets the gate. Quote the read and its
  fallback (e.g. `?? false`).
- The backend newly depends on a request field that clients don't send, with no fallback: this
  meets the gate. A `[deprecated = true]` field is a strong sign clients don't send it.
- No hits, or no search tool available: stay silent.

## Reviewer output guidance

- Comment only when the three-part gate above is satisfied; otherwise stay silent.
- **One comment per touched contract per PR.** If the same payload change spans several
  lines or call sites, post a single comment on the most relevant line — do not repeat
  the same finding across multiple lines or files.
- If a check fails, add a comment and request splitting into
  additive/deprecation follow-up PRs.
- Include the exact serialized contract, the old/new reader, and the concrete
  read or deserialization failure so remediation is actionable.
- When relevant, add that reviewers can see the Backend Best Practices Notion
  document for more context.
