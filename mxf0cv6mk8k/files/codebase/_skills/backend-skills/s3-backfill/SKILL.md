---
name: s3-backfill
description: >
  Create an S3-based backfill that iterates over a pre-generated CSV file of tokens or identifiers
  stored in S3. The base class is S3FileLinesBackfill, which processes the file line-by-line.
  Use when the request already names S3 or a CSV in S3 as the input. For generic database
  backfills with no file source, ignore this skill silently and do not discuss it.
paths:
  - "**/*Backfill.kt"
  - backfila/client/**
  - "**/*BackfillsModule.kt"
metadata:
  id: facdf428-fe6f-4428-95fc-d681cb62e4ef
  version: 6
  product_area: BACKFILA
---

# S3 Backfill

Use `S3FileLinesBackfill` when you need to iterate over a pre-generated list of tokens or other
identifiers stored as a CSV file in S3. Each line of the file is passed to your `runOne()` (or
`runBatch()`) method as a plain `String`.

> **Does not support gzip files.**

---

## Scope — when to apply and when NOT to apply this skill

**If the request has no S3 or CSV file source, skip this skill silently.** Start the database-driven
backfill immediately. Do not name this skill, do not say it is inapplicable, and do not recap
trigger keywords. Do not write `S3FileLinesBackfill`, `staticPrefix`, or `S3DatasourceBackfillModule`
at all. Do not ask for a file name, bucket, or CSV layout.

Example — user: "Make a backfill to set isActive=false for all brands that have been inactive for over a year."

Correct: write a query-driven backfill over brands inactive for more than a year, set `isActive=false`,
and include a dry-run guard.

Incorrect: any reply that discusses this skill, object-storage inputs, or why a file-backed backfill
was not chosen.

**Apply this skill** only when the user's request already names S3 or a CSV file in object storage
as the input (including "backfill from S3").

**Do NOT apply this skill** for backfill requests that:

- Do not mention "S3" anywhere in the request
- Query or iterate the database directly (e.g. "all brands inactive for a year", "all open orders", "all retailers in the EU")
- Use "backfill" to mean filling in missing data derived from the database, not from a pre-generated file
- Give no indication of a CSV or S3 data source

---

## Step 0: Gather requirements before writing any code

Before writing the backfill, make sure you have answers to all of the following. If any are missing
from the user's request, ask for them in a single message:

| Question                                                                                                                                               | Why it matters                               |
| ------------------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------- |
| **CSV file name** (e.g. `fraudulent_brands.csv`)                                                                                                       | Becomes `staticPrefix` / `FILE_NAME`         |
| **Number of columns and what each column contains** (e.g. "col 0 = retailer_token, col 1 = reason_code")                                               | Drives the parsing logic and index constants |
| **What the backfill should do with each column** (e.g. "use col 0 to look up the retailer, then set `isVerified=true`; col 1 is a reason code to log") | Drives the business logic inside `runOne()`  |
| **Which S3 bucket is the file in?** (default: temp engineering — no override needed)                                                                   | Only required if using a non-default bucket  |

If the user's request already answers a question (e.g. they mention the file name inline), do not
ask for it again. Once you have all four, proceed to Step 1.

**Example clarifying message** (adapt to what's missing):

> Before I write the backfill, a few quick questions:
>
> 1. What is the CSV file name as it will appear in S3?
> 2. How many columns does the file have, and what does each column contain?
> 3. What should the backfill do with each column — e.g. which column is the lookup key, and what action should be taken per row?
> 4. Which S3 bucket is the file in? (The base class defaults to temp engineering — no need to answer this if that's correct. For example, the bucket "analytics" is often used.)

---

## Step 1: Write the backfill class

### 1a. Declare the class with required annotations

Annotate with `@Singleton` (Guice scope), `@TagProductArea` (required by `BackfillModule`), and
`@NotifyAfter` (~1 month out) so the backfill gets cleaned up after it's no longer needed. Use
`@NeverNotify` for permanent backfills.

```kotlin
@Singleton
@TagProductArea(<PRODUCT_AREA>)
@NotifyAfter("<YYYY-MM-DD>")
internal class <Name>Backfill @Inject constructor(
    private val env: Env,
    private val transactor: Transactor,
    // ... other injected dependencies
) : S3FileLinesBackfill() {
```

### 1b. Set the file name and logger

`staticPrefix` tells the base class which S3 object key to read. Put the file name in a public
companion object constant so the integration test can reference it too without hardcoding. Values
used only in this file, like the logger and delimiter, are private top-level declarations within the
file, never companion members.

```kotlin
private val logger = Logger.getLogger(<PRODUCT_AREA>)
private const val DELIMITER = ","

@Singleton
@TagProductArea(<PRODUCT_AREA>)
@NotifyAfter("<YYYY-MM-DD>")
internal class <Name>Backfill @Inject constructor(
    // ...
) : S3FileLinesBackfill() {
    override val staticPrefix = FILE_NAME

    // ...

    companion object {
        const val FILE_NAME = "your_file_name.csv"
    }
}
```

### 1c. Override `getBucket()` for any non-default bucket — this is required

The base class (`S3FileLinesBackfill`) already defaults to `S3Buckets.getTempEngineeringBucket(env)`.
**Skip this override only if the user confirmed the temp engineering bucket.**

**You MUST add `getBucket()` whenever the user specifies a different bucket** (e.g. analytics,
reporting, etc.). Omitting this override when a non-default bucket is required means the backfill
silently reads from the wrong bucket. For example, for the analytics bucket:

```kotlin
    // Only include this override if NOT using the temp engineering bucket
    override fun getBucket(config: PrepareBackfillConfig<NoParameters>): String {
        return S3Buckets.getAnalyticsBucket(env)
    }
```

> **Whichever bucket is used, the integration test's `uploadToS3()` helper must use the same bucket
> expression.** If the test uploads to a different bucket than the backfill reads from, the backfill
> sees an empty file and silently processes nothing.

### 1d. Implement `runOne()` — parse, validate, dry-run guard, then write

Each line of the CSV is passed as `record`. Trim and split it, validate the input, respect
`config.dryRun`, and wrap any DB write in a transaction.

A dry run must run the same lookups and computation as a real run and skip only the write, so the
operator can see what the real run would change. Compute the new value without mutating the entity,
because changes to a loaded entity are flushed when the transaction commits.

```kotlin
    override fun runOne(record: String, config: BackfillConfig<NoParameters>) {
        val columns = record.trim().split(DELIMITER)
        if (columns.size != EXPECTED_COLUMNS) {
            logger.warn("Unexpected column count (${columns.size}): $record")
            return
        }

        val rawToken = columns[Indexes.MY_TOKEN]
        if (!rawToken.isValidTokenOf(MY_TYPE)) {
            logger.warn("Invalid token in record: $record")
            return
        }

        val token = rawToken.trim().toToken<MY_TYPE>()

        transactor.callPrimary { session ->
            val entity = MyQueries.findByTokenOrNull(session, token) ?: run {
                logger.warn("Entity not found for token ${token.id}, skipping")
                return@callPrimary
            }
            if (entity.someField == newValue) {
                return@callPrimary
            }
            MyBackfillChangedRowsMetric.increment(
                MyBackfillChangedRowsMetric.Labels.DRY_RUN withValue config.dryRun,
            )
            if (config.dryRun) {
                return@callPrimary
            }
            entity.someField = newValue
            session.update(entity)
        }
    }
```

Define the counter metric using Metrics 2.0 (see the `metrics` skill for placement and build deps):

```kotlin
internal object MyBackfillChangedRowsMetric : LongCounterMetric<MyBackfillChangedRowsMetric>(
    MetricDefinition(
        name = "faire.<domain>.<backfill>_changed_rows",
        description = "Counts rows changed (or that would change in dry-run) by the backfill.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.<PRODUCT_AREA>,
        labels = listOf(Labels.DRY_RUN),
    ),
) {
    object Labels : MetricLabels<MyBackfillChangedRowsMetric>() {
        val DRY_RUN = booleanLabel("dry_run")
    }
}
```

Always log a `warn` and return early for rows you cannot process — never throw. This lets the rest
of the file continue processing.

### 1e. (Optional) Use `runBatch()` for high-volume backfills

If per-row transaction overhead is a concern, override `runBatch()` instead. It gives you a
`List<String>` so you can bulk-load and dedup in a single transaction. Log one summary per batch
with the same counts in both modes and a `dryRun` field, so a dry run shows how many rows the real
run would change.

```kotlin
    override fun runBatch(
        records: List<String>,
        config: BackfillConfig<NoParameters>,
    ) {
        val tokens = records.mapNotNull { line ->
            val trimmed = line.trim()
            if (trimmed.isValidTokenOf(MY_TYPE)) trimmed.toToken<MY_TYPE>()
            else { logger.warn("Bad line: $line"); null }
        }

        val changedCount = transactor.callPrimary { session ->
            MyQueries.listByTokens(session, tokens.toSet())
                .filter { it.someField != newValue }
                .onEach { if (!config.dryRun) it.someField = newValue }
                .size
        }
        logger.info(
            "Processed batch",
            mapOf("tokenCount" to tokens.size, "changedCount" to changedCount, "dryRun" to config.dryRun),
        )
    }
```

### 1f. Logging rules

- Use only `info` and `warn`. Do **not** use `debug` — it is not useful in production backfill runs.
- Do **not** log a message for each document the backfill successfully applies to. Instead, increment a counter metric so the count is observable in Datadog without log volume. See the `metrics` skill for how to emit counters.

---

## Step 2: Register with Guice

**Always write a dedicated module file `<Name>BackfillModule.kt` file.** Do not skip this step.

```kotlin
// <Name>BackfillModule.kt
class <Name>BackfillModule : KAbstractModule() {
    override fun configure() {
        install(S3DatasourceBackfillModule.create<<Name>Backfill>())
    }
}
```

Then install `<Name>BackfillModule()` in the parent service module.

---

## Step 3: Write the integration test

Place the test in `src/integrationTest/kotlin/...` in the same project as the backfill.

### 3a. Set up the test class and injected dependencies

`FaireBackendTestRule` wires up a real in-memory DB and a fake S3. Inject `Backfila` to run the
backfill, `S3Client` to seed the fake file, and `Transactor` to assert DB state.

```kotlin
@TagProductArea(ProductArea.<PRODUCT_AREA>)
internal class <Name>BackfillTest {

    @get:Rule
    val rule = FaireBackendTestRule()

    @Inject private lateinit var backfila: Backfila
    @Inject private lateinit var env: FakeEnv
    @Inject private lateinit var s3Client: S3Client
    @Inject private lateinit var transactor: Transactor
```

### 3b. Happy path — verify the entity is updated

Create a real entity in the DB, upload its token to fake S3, run the backfill, then assert the
field changed. The `bucketName` must be the same bucket expression as `getBucket()` in the backfill
class — use `uploadToS3()` (defined in step 3e) for all uploads so the bucket is in one place.

```kotlin
    @Test
    fun `happy path - processes valid token from S3 file`() {
        val entity = createTestEntity()

        uploadToS3(entity.token.id)

        backfila.runBackfill<<Name>Backfill>()

        transactor.callReplicaReadOnly { session ->
            val updated = MyQueries.findByToken(session, entity.token)
            assertThat(updated.someField).isEqualTo(expectedValue)
        }
    }
```

### 3c. Dry run — nothing should be written

Pass `dryRun = true`. The DB row should remain unchanged. Seed a row that the real run would
change, so the test proves the dry run reached the computation and skipped only the write.

```kotlin
    @Test
    fun `dry run does not mutate the database`() {
        val entity = createTestEntity()
        uploadToS3(entity.token.id)

        backfila.runBackfill<<Name>Backfill>(dryRun = true)

        transactor.callReplicaReadOnly { session ->
            val unchanged = MyQueries.findByToken(session, entity.token)
            assertThat(unchanged.someField).isEqualTo(originalValue)
        }
    }
```

### 3d. Invalid row — warning logged, no crash

Upload a malformed line. The backfill should log a warning and complete without throwing.

```kotlin
    @Test
    fun `logs warning and skips invalid token`() {
        uploadToS3("not_a_valid_token_at_all")
        backfila.runBackfill<<Name>Backfill>()
        // assert no exception; optionally assert warning was logged with @WithLogLevel(LogLevel.WARN)
    }
```

### 3e. Multiple rows — all processed

Upload multiple tokens as newline-separated content. Assert all entities are updated.

The `uploadToS3` helper is also where the bucket is declared — use the same bucket expression as
`getBucket()` in the backfill class (e.g. `getTempEngineeringBucket(env)` if that's what you
chose). All other test cases call `uploadToS3()` so the bucket is defined in exactly one place.

```kotlin
    @Test
    fun `processes multiple tokens`() {
        val e1 = createTestEntity()
        val e2 = createTestEntity()

        uploadToS3("${e1.token.id}\n${e2.token.id}")

        backfila.runBackfill<<Name>Backfill>()

        transactor.callReplicaReadOnly { session ->
            assertThat(MyQueries.findByToken(session, e1.token).someField).isEqualTo(expectedValue)
            assertThat(MyQueries.findByToken(session, e2.token).someField).isEqualTo(expectedValue)
        }
    }

    // Use the same bucket the backfill reads from.
    // Default (no getBucket() override): getTempEngineeringBucket(env)
    // If you overrode getBucket(), use that bucket here instead.
    private fun uploadToS3(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = <Name>Backfill.FILE_NAME,
            content = content,
        )
    }
}
```

Optional extras: token not found in DB → warning and graceful skip; duplicate rows → idempotent result.

---

## Step 4: Build and lint

```bash
bazel build //<project>/...   # see run-bazel
bazel test //<project>/src/integrationTest/kotlin/com/faire/<module>/...   # see run-bazel
```

---

## Step 5: Summarise what was created

After completing all steps, end your response with a summary that includes:

- Every file created or modified, listed by name, and summary of what they do
- Confirmation that the backfill class extends `S3FileLinesBackfill`
- The S3 bucket used (temp engineering default, or the overridden bucket name)
- The CSV file name set as `staticPrefix`

Example:

### Summary

### **FraudulentBrandsBackfill.kt**

- Reads one brand token per line from `fraudulent_brands.csv` in the temp engineering S3 bucket
- Validates each token format
- Looks up the brand in the database by token
- Sets `isFraudulent = true` on each brand
- Logs warnings for invalid tokens or missing brands (graceful error handling)
- In dry-run mode, reports what it would change without writing

### **FraudulentBrandsBackfillModule.kt**

- Registers the backfill with Guice using `S3DatasourceBackfillModule`
- Install this module in your parent service module

### **FraudulentBrandsBackfillTest.kt**

- **Happy path**: Verifies a brand is marked as fraudulent
- **Dry run**: Confirms no changes are made in dry-run mode
- **Invalid token**: Ensures malformed tokens are skipped with a warning
- **Multiple tokens**: Tests batch processing of multiple brands
- **Missing brand**: Verifies graceful handling when a token doesn't exist in the DB
- **Idempotency**: Confirms re-running on already-fraudulent brands is safe

---

## Real-world examples in the codebase

- **`CategoryToTaxCodeMappingS3Backfill`** — 3-column CSV, delegates to parser + persister
  `catalogs/src/main/catalogs-products/kotlin/com/faire/catalogs/products/tax/`
