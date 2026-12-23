# Test templates for a converted job

Replace `MyJob`, `MyJobHandler`, `MyJobPreprocessor`, and the constructor arguments with the real
ones. Keep the test names; they are what reviewers look for. Follow the `kotlin-testing` skill for
which source set each test belongs in (unit for (c), component for (a) and (b) unless the module's
existing tests for this job already live elsewhere).

## (a) Gson compatibility — mandatory

Modelled on `EntityChangedEventJobSerializationTest` in `core/core-events`. The legacy JSON must be a
full payload for the job with every existing field present and **without** `source_database_type`;
copy it from an existing serialization test, or build a job with all fields set, call `gson.toJson`,
and delete the `source_database_type` key. Gson leaves missing fields `null` rather than failing, so a
one-field stub would make the legacy test pass for any input; the assertions on the existing fields are
what prove the JSON is a faithful legacy payload.

`gson.fromJson<MyJob>(json)` is the Faire reified extension from `com.faire.common.fromJson`; import it
rather than falling back to `gson.fromJson(json, MyJob::class.java)`.

```kotlin
import com.faire.common.fromJson
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.persistence.DatabaseType
import com.faire.test.FaireTestRule
import com.google.gson.Gson

@TagProductArea(ProductArea.<AREA>)
internal class MyJobSerializationTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(BaseGsonTypeAdapterModule())
        .build()

    @Inject
    private lateinit var gson: Gson

    @Test
    fun `deserialize without sourceDatabaseType leaves field null for old payloads`() {
        val json = """{"<existing_field>":"<value>","<other_existing_field>":<other_value>}"""

        val job = gson.fromJson<MyJob>(json)

        assertThat(job.sourceDatabaseType).isNull()
        assertThat(job.<existingField>).isEqualTo(<value>)
        assertThat(job.<otherExistingField>).isEqualTo(<otherValue>)
    }

    @Test
    fun `serialize and deserialize sourceDatabaseType`() {
        val job = MyJob(
            <existingField> = <value>,
            sourceDatabaseType = DatabaseType.CRDB,
        )

        val json = gson.toJson(job)
        val roundTripped = gson.fromJson<MyJob>(json)

        assertThat(json).contains("\"source_database_type\":\"CRDB\"")
        assertThat(roundTripped.sourceDatabaseType).isEqualTo(DatabaseType.CRDB)
    }
}
```

## (b) Routing — mandatory

Install `TestJobDatabaseRouterModule(DatabaseType.CRDB)` as an extra module so the injected
`JobDatabaseRouter` binds **only** CRDB (to the test's default `Transactor`). The same injector then
covers all three cases: null → default, `CRDB` → bound, `MYSQL` → unbound. Add it to the handler's
existing component test class rather than creating a second injector.

`JobDatabaseRouter.withSourceDatabase` throws with this exact message (assert it with
`isIllegalStateException("...")`, substituting the converted job's `simpleName` for `MyJob`):

`<JobSimpleName> is stamped MYSQL but that database is not bound in this service; available: [CRDB]`

```kotlin
@TagProductArea(ProductArea.<AREA>)
internal class MyJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            <existing modules>,
            TestJobDatabaseRouterModule(DatabaseType.CRDB),
        )
        .build()

    @Inject
    private lateinit var handler: MyJobHandler

    @Test
    fun `null sourceDatabaseType is handled against the default transactor`() {
        val id = <write the row the job acts on via the default transactor>

        val jobRun = handler.handle(MyJob(<existingField> = id))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        <assert the effect the handler has on the row>
    }

    @Test
    fun `sourceDatabaseType not bound in this service throws`() {
        val id = <write the row the job acts on via the default transactor>

        assertThatThrownBy {
            handler.handle(MyJob(<existingField> = id, sourceDatabaseType = DatabaseType.MYSQL))
        }.isIllegalStateException(
            "MyJob is stamped MYSQL but that database is not bound in this service; available: [CRDB]",
        )
    }
}
```

If the handler is exercised through `TestJobPublisher` / the queue instead of a direct `handle()` call,
keep the direct call for these two tests; the assertion is on the routing decision, not on queue
behaviour.

Unit-level alternative when the handler can be constructed directly: build the router with
`TestJobDatabaseRouters.boundOnlyTo(defaultTransactor, DatabaseType.CRDB)` and pass it to the
constructor.

## (c) Preprocessor separation — only when a preprocessor exists

Modelled on `EntityChangedEventJobPreprocessorTest.same table with different sourceDatabaseType is not
combined` in `core/core-events`. The base class does the partitioning; this test proves the concrete
preprocessor still carries `databaseType` onto every job it constructs (the base class `check` also
fails the test if it does not).

```kotlin
@TagProductArea(ProductArea.<AREA>)
internal class MyJobPreprocessorTest {
    private val preprocessor = MyJobPreprocessor()

    @Test
    fun `jobs with different sourceDatabaseType are not combined`() {
        val merged = preprocessor.prepublish(
            listOf(
                jobWithZeroDelay(<mergeKey> = "a", sourceDatabaseType = DatabaseType.MYSQL),
                jobWithZeroDelay(<mergeKey> = "a", sourceDatabaseType = DatabaseType.CRDB),
                jobWithZeroDelay(<mergeKey> = "a", sourceDatabaseType = DatabaseType.MYSQL),
            ),
        )

        assertThat(merged).containsExactly(
            jobWithZeroDelay(<mergeKey> = "a", <merged contents of jobs 1 and 3>, sourceDatabaseType = DatabaseType.MYSQL),
            jobWithZeroDelay(<mergeKey> = "a", <contents of job 2>, sourceDatabaseType = DatabaseType.CRDB),
        )
    }

    private fun jobWithZeroDelay(
        <mergeKey>: String,
        sourceDatabaseType: DatabaseType? = null,
    ): JobWithDelay<MyJob> = JobWithDelay(
        job = MyJob(<mergeKey> = <mergeKey>, sourceDatabaseType = sourceDatabaseType),
        delay = Duration.ZERO,
    )
}
```

Output order follows first appearance of each `sourceDatabaseType` in the input, then whatever order the
concrete `prepublishForDatabase` produces within a database.

## (d) Pre-publish suppression separation — when suppression exists

Add this case beside the existing tests for the throttle, deduplication, debounce, or idempotency
component found in step 3. Use the real collaborator rather than testing the key data class directly.
The test must make two requests with the same logical identity and version before the suppression TTL
expires, differing only by database, and assert that both database-stamped jobs are published.

```kotlin
@Test
fun `same logical job is not suppressed across databases`() {
    val mysqlSession = <WriteSession whose databaseType is MYSQL>
    val crdbSession = <WriteSession whose databaseType is CRDB>
    val entity = <same logical entity identity and version for both calls>

    publisher.publishIfNeeded(mysqlSession, entity)
    publisher.publishIfNeeded(crdbSession, entity)

    assertThat(jobPublisher.getJobsByType<MyJob>()).containsExactlyInAnyOrder(
        MyJob(<same identity and version>, sourceDatabaseType = DatabaseType.MYSQL),
        MyJob(<same identity and version>, sourceDatabaseType = DatabaseType.CRDB),
    )
}
```

Keep or add the same-database counterpart: two requests with the same identity, version, and
`sourceDatabaseType` inside the window still produce one job. If the suppression key is a serialized
Redis key, exercise the cache client used by production so the test fails when the database field is
missing from the actual key.
