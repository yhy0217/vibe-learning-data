package com.faire.backfila.client.internal

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createWetRun
import app.cash.backfila.protos.clientservice.RunBatchRequest
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER
import com.faire.backfila.BackfilaSetting.BACKFILA_DATABASE_THROTTLER_ENFORCED
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.metrics.BackfillRunMetric
import com.faire.backfila.client.metrics.BackfillRunMetric.Labels
import com.faire.backfila.client.runBackfill
import com.faire.backfila.client.throttle.DatabaseThrottlerCheckInMetric
import com.faire.backfila.client.throttle.ThrottleWorkload
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.Clock
import com.faire.persistence.DbTestEntity
import com.faire.persistence.DbTestEntityTable
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.test.DisableInjectorCache
import com.faire.vendor.datadog.DatadogSeries
import com.faire.vendor.datadog.FakeDatadogApi
import com.faire.vendor.datadog.FakeDatadogApiModule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.BACKFILA)
@RunWith(Parameterized::class)
@DisableInjectorCache
internal class SimpleBackfillOperatorTest(private val getPartitionsFromReplica: Boolean) {
    @get:Rule
    val rule = FaireCockroachDbPersistenceTestRule.Builder()
        .extraModules(
            FakeDatadogApiModule,
            object : KAbstractModule() {
                override fun configure() {
                    install(BackfillModule.create<SimpleBackfill>())
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbTestEntityFactory: DbTestEntity.Factory

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var simpleBackfill: SimpleBackfill

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var datadogApi: FakeDatadogApi

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var backend: HibernateBackfilaBackend

    @Before
    fun setUp() {
        simpleBackfill.getPartitionsFromReplica = getPartitionsFromReplica
    }

    @Test
    fun `runBatch - record metric as expected when in the rollout`() {
        val backfillRunIdGenerator = AtomicInteger(10)

        runBackfill()

        assertThatMetric(BackfillRunMetric)
            .withLabels(
                Labels.BACKFILL_ID withValue backfillRunIdGenerator.getAndIncrement().toString(),
                Labels.RESOURCE_NAME withValue SimpleBackfill::class.jvmName,
                Labels.RUN withValue BackfillRunMetric.Run.DRY_RUN,
            ).hasCountOf(2)

        assertThatMetric(BackfillRunMetric)
            .withLabels(
                Labels.BACKFILL_ID withValue backfillRunIdGenerator.getAndIncrement().toString(),
                Labels.RESOURCE_NAME withValue SimpleBackfill::class.jvmName,
                Labels.RUN withValue BackfillRunMetric.Run.WET_RUN,
            ).hasCountOf(2)
    }

    @Test
    fun `wet runBatch still applies when binlog lag would postpone`() {
        settingsMutator.writeSingleValue(
            BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES,
            listOf(SimpleBackfill::class.jvmName),
        )
        val seededQuery = setBinlogLagSeconds(TimeUnit.MINUTES.toSeconds(25).toDouble())

        transactor.callPrimary { session ->
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "one",
            )
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "two",
            )
        }

        backfila.runBackfill<SimpleBackfill>(dryRun = false)
        assertThat(getNames()).isEqualTo(setOf("Updated one", "Updated two"))

        assertThat(datadogApi.metricDataQueries).containsExactly(seededQuery)
        assertCheckInCount(DatabaseThrottlerCheckInMetric.Result.POSTPONE, count = 1)
    }

    @Test
    fun `wet runBatch admits when binlog lag is healthy`() {
        settingsMutator.writeSingleValue(
            BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES,
            listOf(SimpleBackfill::class.jvmName),
        )
        val seededQuery = setBinlogLagSeconds(0.0)

        transactor.callPrimary { session ->
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "one",
            )
        }

        backfila.runBackfill<SimpleBackfill>(dryRun = false)
        assertThat(getNames()).isEqualTo(setOf("Updated one"))

        assertThat(datadogApi.metricDataQueries).containsExactly(seededQuery)
        assertCheckInCount(DatabaseThrottlerCheckInMetric.Result.ADMIT, count = 1)
    }

    @Test
    fun `enforced runBatch applies and returns a backoff when binlog lag postpones`() {
        settingsMutator.writeSingleValue(
            BACKFILA_DATABASE_THROTTLER_BACKFILL_NAMES,
            listOf(SimpleBackfill::class.jvmName),
        )
        settingsMutator.writeSingleValue(BACKFILA_DATABASE_THROTTLER_ENFORCED, true)
        val seededQuery = setBinlogLagSeconds(TimeUnit.MINUTES.toSeconds(25).toDouble())

        transactor.callPrimary { session ->
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "one",
            )
        }

        val run = backfila.createWetRun<SimpleBackfill>()
        run.precomputeRemaining()
        run.scanRemaining()
        val batch = run.batchesToRunSnapshot.first()

        val request = RunBatchRequest.Builder()
            .backfill_id(run.backfillRunId)
            .partition_name(batch.partitionName)
            .batch_range(batch.batchRange)
            .parameters(run.parameters)
            .dry_run(false)
            .batch_size(run.batchSize)
            .build()

        with(backend.create(SimpleBackfill::class.jvmName)!!.runBatch(request)) {
            assertThat(backoff_ms).isPositive()
            assertThat(remaining_batch_range).isNull()
        }
        assertThat(getNames()).isEqualTo(setOf("Updated one"))
        assertThat(datadogApi.metricDataQueries).containsExactly(seededQuery)
        assertCheckInCount(DatabaseThrottlerCheckInMetric.Result.POSTPONE, count = 1)
    }

    private fun assertCheckInCount(result: DatabaseThrottlerCheckInMetric.Result, count: Int) {
        assertThatMetric(DatabaseThrottlerCheckInMetric)
            .withLabels(
                DatabaseThrottlerCheckInMetric.Labels.WORKLOAD withValue ThrottleWorkload.BACKFILL,
                DatabaseThrottlerCheckInMetric.Labels.RESOURCE_NAME withValue SimpleBackfill::class.jvmName,
                DatabaseThrottlerCheckInMetric.Labels.RESULT withValue result,
            )
            .hasCountOf(count)
    }

    private fun setBinlogLagSeconds(lagSeconds: Double): Triple<Long, Long, String> {
        val replica = settings.get(BACKFILA_DATABASE_THROTTLER_BINLOG_REPLICA_IDENTIFIER)
        val lookbackSeconds = 300L
        val to = clock.currentTimeSeconds()
        val from = to - lookbackSeconds
        val query = "max:aws.rds.aurora_binlog_replica_lag{dbinstanceidentifier:$replica}"
        val key = Triple(from, to, query)
        datadogApi.seriesByQuery[key] = listOf(
            DatadogSeries(
                tag_set = listOf(),
                pointlist = listOf(listOf(to.toDouble() * 1000, lagSeconds)),
            ),
        )
        return key
    }

    private fun runBackfill() {
        transactor.callPrimary { session ->
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "one",
            )
            dbTestEntityFactory.create(
                session = session,
                version = 1L,
                name = "two",
            )
            dbTestEntityFactory.create(
                session = session,
                version = 10L,
                name = "three",
            )
            dbTestEntityFactory.create(
                session = session,
                version = 3L,
                name = "four",
            )
        }

        val unmodifiedNames = setOf(
            "one",
            "two",
            "three",
            "four",
        )

        val modifiedNames = setOf(
            "Updated one",
            "Updated two",
            "three",
            "four",
        )

        backfila.runBackfill<SimpleBackfill>(dryRun = true)
        assertThat(getNames()).isEqualTo(unmodifiedNames)

        backfila.runBackfill<SimpleBackfill>(dryRun = false)
        assertThat(getNames()).isEqualTo(modifiedNames)
    }

    private fun getNames(): Set<String> {
        return transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbTestEntityTable)
                    .list()
                    .mapNotNullToSet { it.name }
            }
        }
    }

    companion object {
        @Parameterized.Parameters(name = "get partitions from replica={0}")
        @JvmStatic
        fun parameters(): List<Boolean> {
            return listOf(true, false)
        }
    }
}
