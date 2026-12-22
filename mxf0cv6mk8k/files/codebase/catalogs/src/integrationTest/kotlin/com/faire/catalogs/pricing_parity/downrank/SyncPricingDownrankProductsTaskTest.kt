package com.faire.catalogs.pricing_parity.downrank

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankScores
import com.faire.catalogs.persistence.pricing_parity.downrank.entities.PricingDownrankSignal
import com.faire.catalogs.persistence.pricing_parity.downrank.queries.PricingDownrankProductSignalQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankBadRunGuardTrippedMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankRowsWrittenMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSignalActiveProductsMetric
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncMetricMode
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncMetricOutcome
import com.faire.catalogs.pricing_parity.downrank.metrics.PricingDownrankSyncRunMetric
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankScoreWriterAdapter
import com.faire.catalogs.pricing_parity.downrank.service.DynamoPricingDownrankWriteException
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankBadRunGuardEvaluation
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankDailySyncOutcome
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankProductsTableDef
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankScoreWriter
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSignalSource
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncCoordinator
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncPartialFailureException
import com.faire.catalogs.pricing_parity.downrank.service.PricingDownrankSyncService
import com.faire.catalogs.pricing_parity.downrank.task.SyncPricingDownrankProductsTask
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR
import com.faire.catalogs.settings.PricingResolutionSettings.PRICING_DOWNRANK_SYNC_MODE
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.env.Env
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.catalogs.pricing_parity.downrank.PricingDownrankSyncMode
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.tasks.TaskDefinitions
import com.faire.vendor.amazon.dynamodb.DynamoDBKey
import com.faire.vendor.amazon.dynamodb.DynamoDBTableFactory
import com.faire.vendor.amazon.dynamodb.FaireDynamoDBClient
import com.faire.vendor.amazon.dynamodb.recreateTable
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import software.amazon.awssdk.services.dynamodb.model.ResourceNotFoundException
import software.amazon.awssdk.services.dynamodb.model.WriteRequest
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

private const val DEADLINE_DAYS = 8L
private const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
private val RUN_TIME = DateTime(2026, 12, 14, 16, 0, DateTimes.EASTERN_TIMEZONE)
private val PINNED_TIME = DateTime.parse("2026-12-14T00:00:00.000Z")
private val OVERDUE_BEFORE_PINNED = PINNED_TIME.minusDays(DEADLINE_DAYS.toInt() + 2)
private val OVERDUE_ONLY_AT_RUN_TIME = PINNED_TIME.minusDays(DEADLINE_DAYS.toInt()).plusHours(6)

@MiskTest(startService = true)
@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SyncPricingDownrankProductsTaskTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: SyncPricingDownrankProductsTask

    @Inject
    private lateinit var coordinator: PricingDownrankSyncCoordinator

    @Inject
    private lateinit var taskDefinitions: TaskDefinitions

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var syncService: PricingDownrankSyncService

    @Inject
    private lateinit var signalSources: Set<PricingDownrankSignalSource>

    @Inject
    private lateinit var scoreWriter: PricingDownrankScoreWriter

    @Inject
    private lateinit var dynamoDBTableFactory: DynamoDBTableFactory

    @Inject
    private lateinit var dynamoDBClient: FaireDynamoDBClient

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var priceHelper: ProductUniverseProductOptionPriceTestHelper

    private lateinit var tableName: String

    @BeforeEach
    fun setUp() {
        clock.setNow(RUN_TIME)
        tableName = PricingDownrankProductsTableDef.entry.getTableName(env)
        dynamoDBTableFactory.recreateTable(
            tableName = tableName,
            key = PricingDownrankProductsTableDef.entry.getKeySchema(),
        )
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, DEADLINE_DAYS)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SHADOW_PINNED_UTC_HOUR, 0L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 500L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT, 50L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MIN_BASELINE_FOR_PERCENT_GUARD, 20L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS, 2500L)
    }

    @Test
    fun `default mode is OFF, task is registered, and running in OFF performs no writes`() {
        assertThat(settings.get(PRICING_DOWNRANK_SYNC_MODE))
            .isEqualTo(PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_OFF)
        assertThat(taskDefinitions[SyncPricingDownrankProductsTask::class]).isNotNull()

        val brand = brandBuilderProvider.get().build()
        val productToken = Token.generate<PRODUCT>()
        createOverdueIssue(brandToken = brand.token, productToken = productToken, readyForActionsAt = OVERDUE_BEFORE_PINNED)

        task.doWork()

        assertThat(allPersistedSignalRows()).isEmpty()
        assertThat(dynamoDBClient.getItem(tableName, productKey(productToken))).isNull()
        assertRunCount(PricingDownrankSyncMetricMode.OFF, PricingDownrankSyncMetricOutcome.SKIPPED_OFF, 1)
    }

    @Test
    fun `SHADOW mode with zero active products emits verifiable empty summary and performs zero writes`() {
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_SHADOW)

        val outcome = coordinator.runDailySync() as PricingDownrankDailySyncOutcome.Shadowed
        val shadowRun = outcome.shadowRun

        assertThat(shadowRun.targetSnapshotDate).isEqualTo(LocalDate(2026, 12, 14))
        assertThat(shadowRun.scheduledDagCutoffTimeUtc).isEqualTo("2026-12-14T00:00:00.000Z")
        assertThat(shadowRun.replicaEvaluationTimeUtc).isEqualTo("2026-12-14T21:00:00.000Z")
        assertThat(shadowRun.expectedProductCount).isEqualTo(0)
        assertThat(shadowRun.batches).isEmpty()
        assertThat(shadowRun.checksumSha256).isEqualTo(EMPTY_SHA256)
        assertThat(allPersistedSignalRows()).isEmpty()

        assertThatMetric(PricingDownrankSignalActiveProductsMetric)
            .withLabels(
                PricingDownrankSignalActiveProductsMetric.Labels.MODE withValue PricingDownrankSyncMetricMode.SHADOW,
                PricingDownrankSignalActiveProductsMetric.Labels.SIGNAL withValue
                    PricingDownrankSignalActiveProductsMetric.COMBINED_SIGNAL_LABEL,
            )
            .hasValueOf(0L)
        assertRunCount(PricingDownrankSyncMetricMode.SHADOW, PricingDownrankSyncMetricOutcome.SUCCESS, 1)
    }

    @Test
    fun `SHADOW mode emits complete multi-batch output with verifiable checksum and performs zero writes`() {
        val brand = brandBuilderProvider.get().build()
        val scheduledProducts = (1..5).map { Token.generate<PRODUCT>() }
        for (productToken in scheduledProducts) {
            createOverdueIssue(brand.token, productToken, OVERDUE_BEFORE_PINNED)
        }
        val liveOnlyProduct = Token.generate<PRODUCT>()
        createOverdueIssue(brand.token, liveOnlyProduct, OVERDUE_ONLY_AT_RUN_TIME)

        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_SHADOW)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS, 4L)
        val multiBatchCoordinator = PricingDownrankSyncCoordinator(
            transactor = transactor,
            syncService = syncService,
            signalSources = signalSources,
            scoreWriter = scoreWriter,
            settings = settings,
            clock = clock,
            shadowMaxBatchSize = 2,
        )

        val outcome = multiBatchCoordinator.runDailySync() as PricingDownrankDailySyncOutcome.Shadowed
        val shadowRun = outcome.shadowRun
        val guardTrip = outcome.guardEvaluation as PricingDownrankBadRunGuardEvaluation.Tripped
        assertThat(guardTrip.reason)
            .isEqualTo(PricingDownrankBadRunGuardTrippedMetric.Reason.EXCEEDED_MAX_INITIAL_ACTIVE_PRODUCTS)

        assertThat(allPersistedSignalRows()).isEmpty()
        for (productToken in scheduledProducts + liveOnlyProduct) {
            assertThat(dynamoDBClient.getItem(tableName, productKey(productToken))).isNull()
        }

        assertThat(shadowRun.targetSnapshotDate).isEqualTo(LocalDate(2026, 12, 14))
        assertThat(shadowRun.scheduledDagCutoffTimeUtc).isEqualTo("2026-12-14T00:00:00.000Z")
        assertThat(shadowRun.replicaEvaluationTimeUtc).isEqualTo("2026-12-14T21:00:00.000Z")
        assertThat(shadowRun.expectedProductCount).isEqualTo(5)
        assertThat(shadowRun.batches.map { it.batchIndex }).containsExactly(0, 1, 2)
        assertThat(shadowRun.batches.map { it.totalBatches }).containsExactly(3, 3, 3)
        assertThat(shadowRun.batches.map { it.batchSize }).containsExactly(2, 2, 1)
        assertThat(shadowRun.liveReplicaActiveCount).isEqualTo(6)
        assertThat(shadowRun.cutoffVsLiveAddedCount).isEqualTo(1)
        assertThat(shadowRun.cutoffVsLiveDroppedCount).isEqualTo(0)

        val reconstructedEntries = shadowRun.batches.flatMap { batch ->
            (batch.toLogMetadata(shadowRun)[CustomLogDetails.key("entries")] as String).split(",")
        }
        val expectedEntries = scheduledProducts.map { "${it.id}:99" }.sorted()
        assertThat(reconstructedEntries).containsExactlyElementsOf(expectedEntries)
        assertThat(sha256Hex(reconstructedEntries.joinToString("\n"))).isEqualTo(shadowRun.checksumSha256)

        assertThatMetric(PricingDownrankSignalActiveProductsMetric)
            .withLabels(
                PricingDownrankSignalActiveProductsMetric.Labels.MODE withValue PricingDownrankSyncMetricMode.SHADOW,
                PricingDownrankSignalActiveProductsMetric.Labels.SIGNAL withValue
                    PricingDownrankSignalActiveProductsMetric.COMBINED_SIGNAL_LABEL,
            )
            .hasValueOf(5L)
        assertRunCount(PricingDownrankSyncMetricMode.SHADOW, PricingDownrankSyncMetricOutcome.SUCCESS, 1)
    }

    @Test
    fun `WRITE bootstraps, lifts, then renews current TTLs across consecutive guard trips`() {
        val brand = brandBuilderProvider.get().build()
        val product1 = Token.generate<PRODUCT>()
        val product2 = Token.generate<PRODUCT>()
        val product3 = Token.generate<PRODUCT>()

        val price1 = createOverdueIssue(brand.token, product1, OVERDUE_BEFORE_PINNED)
        val price2 = createOverdueIssue(brand.token, product2, OVERDUE_BEFORE_PINNED)
        val price3 = createOverdueIssue(brand.token, product3, OVERDUE_BEFORE_PINNED)

        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 1L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS, 10L)

        val run1 = coordinator.runDailySync()
        assertThat(run1).isInstanceOf(PricingDownrankDailySyncOutcome.Written::class.java)
        assertThat(allPersistedSignalRows().map { it.productToken }).containsExactlyInAnyOrder(product1, product2, product3)
        assertThat(dynamoScore(product1)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)
        assertThat(dynamoScore(product2)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)
        assertThat(dynamoScore(product3)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)
        assertRowsWritten(PricingDownrankRowsWrittenMetric.WriteType.ACTIVE, 3L)

        resolveIssue(price1)
        clock.setNow(RUN_TIME.plusDays(1))
        val run2 = coordinator.runDailySync()
        assertThat(run2).isInstanceOf(PricingDownrankDailySyncOutcome.Written::class.java)
        assertThat(allPersistedSignalRows().map { it.productToken }).containsExactlyInAnyOrder(product2, product3)
        assertThat(dynamoScore(product1)).isEqualTo(PricingDownrankScores.LIFTED_SCORE)
        assertThat(dynamoScore(product2)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)
        assertThat(dynamoScore(product3)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)

        resolveIssue(price2)
        resolveIssue(price3)
        val pendingAdd = Token.generate<PRODUCT>()
        createOverdueIssue(brand.token, pendingAdd, OVERDUE_BEFORE_PINNED)
        val unchanged = allPersistedSignalRows()
        val liftTtl = dynamoValue(product1, "ttl")
        clock.setNow(RUN_TIME.plusDays(2))
        val tripped = coordinator.runDailySync() as PricingDownrankDailySyncOutcome.GuardTripped
        assertThat(tripped.evaluation.reason)
            .isEqualTo(PricingDownrankBadRunGuardTrippedMetric.Reason.EXCEEDED_MAX_CHANGED_PRODUCTS)
        assertThat(listOf(product2, product3)).allSatisfy { token ->
            assertThat(dynamoValue(token, "ttl")).isEqualTo(RUN_TIME.plusDays(4).millis / 1000)
        }
        clock.setNow(RUN_TIME.plusDays(3))
        assertThat(coordinator.runDailySync()).isInstanceOf(PricingDownrankDailySyncOutcome.GuardTripped::class.java)
        assertThat(listOf(product2, product3)).allSatisfy { token ->
            assertThat(dynamoValue(token, "ttl")).isEqualTo(RUN_TIME.plusDays(5).millis / 1000)
            assertThat(dynamoScore(token)).isEqualTo(PricingDownrankScores.EGREGIOUS_MSRP_SCORE)
        }
        assertThat(dynamoScore(pendingAdd)).isNull()
        assertThat(dynamoValue(product1, "ttl")).isEqualTo(liftTtl)
        assertThat(allPersistedSignalRows()).containsExactlyInAnyOrderElementsOf(unchanged)
        assertRunCount(PricingDownrankSyncMetricMode.WRITE, PricingDownrankSyncMetricOutcome.GUARD_TRIPPED, 2)
        assertThatMetric(PricingDownrankBadRunGuardTrippedMetric)
            .withLabels(
                PricingDownrankBadRunGuardTrippedMetric.Labels.MODE withValue PricingDownrankSyncMetricMode.WRITE,
                PricingDownrankBadRunGuardTrippedMetric.Labels.REASON withValue
                    PricingDownrankBadRunGuardTrippedMetric.Reason.EXCEEDED_MAX_CHANGED_PRODUCTS,
            )
            .hasCountOf(2)
        assertThat(TestErrorAppender.takeMessages()).containsExactly(
            "pricing_downrank_bad_run_guard_tripped",
            "pricing_downrank_bad_run_guard_tripped",
        )
    }

    @Test
    fun `WRITE mode empty initial state blocks runaway count exceeding maxInitialActiveProducts`() {
        val brand = brandBuilderProvider.get().build()
        val products = (1..3).map { Token.generate<PRODUCT>() }
        for (productToken in products) {
            createOverdueIssue(brand.token, productToken, OVERDUE_BEFORE_PINNED)
        }

        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_INITIAL_ACTIVE_PRODUCTS, 2L)

        val outcome = coordinator.runDailySync()
        assertThat(outcome).isInstanceOf(PricingDownrankDailySyncOutcome.GuardTripped::class.java)
        assertThat((outcome as PricingDownrankDailySyncOutcome.GuardTripped).evaluation.reason)
            .isEqualTo(PricingDownrankBadRunGuardTrippedMetric.Reason.EXCEEDED_MAX_INITIAL_ACTIVE_PRODUCTS)
        assertThat(allPersistedSignalRows()).isEmpty()
        for (productToken in products) {
            assertThat(dynamoDBClient.getItem(tableName, productKey(productToken))).isNull()
        }
        assertThat(TestErrorAppender.takeMessages()).containsExactly("pricing_downrank_bad_run_guard_tripped")
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `partial Dynamo failure preserves diagnostics and only deletes succeeded unguarded drops`(guarded: Boolean) {
        val brand = brandBuilderProvider.get().build()
        val products = (1..30).map { Token.generate<PRODUCT>() }
        val priceTokens = products.map { createOverdueIssue(brand.token, it, OVERDUE_BEFORE_PINNED) }

        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 100L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT, 100L)

        val initialOutcome = coordinator.runDailySync()
        assertThat(initialOutcome).isInstanceOf(PricingDownrankDailySyncOutcome.Written::class.java)
        val initialRows = allPersistedSignalRows()
        assertThat(initialRows).hasSize(30)

        for (priceToken in priceTokens) {
            resolveIssue(priceToken)
        }
        clock.setNow(RUN_TIME.plusDays(1))
        if (guarded) settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 1L)

        var failSecondBatch = true
        var batchCalls = 0
        val fatalCause = ResourceNotFoundException.builder().message("table temporarily missing").build()
        val faultDynamoClient = object : FaireDynamoDBClient by dynamoDBClient {
            override fun batchPutItems(
                tableName: String,
                entries: Map<DynamoDBKey, Map<String, Any?>>,
                unprocessedCallback: (Map<String, List<WriteRequest>>) -> Unit,
            ) {
                batchCalls += 1
                if (failSecondBatch && batchCalls >= 2) {
                    throw fatalCause
                }
                dynamoDBClient.batchPutItems(tableName, entries, unprocessedCallback)
            }
        }
        val faultCoordinator = PricingDownrankSyncCoordinator(
            transactor = transactor,
            syncService = syncService,
            signalSources = signalSources,
            scoreWriter = DynamoPricingDownrankScoreWriterAdapter(
                DynamoPricingDownrankScoreWriter(
                    dynamoDBClient = faultDynamoClient,
                    transactor = transactor,
                    clock = clock,
                    env = env,
                ),
            ),
            settings = settings,
            clock = clock,
        )

        var thrownPartial: PricingDownrankSyncPartialFailureException? = null
        assertThatThrownBy {
            faultCoordinator.runDailySync()
        }.isInstanceOf(PricingDownrankSyncPartialFailureException::class.java)
            .satisfies({ thrown ->
                thrownPartial = thrown as PricingDownrankSyncPartialFailureException
            })

        val partial = thrownPartial!!
        assertThat(partial.failedProductTokens).hasSize(5)
        assertThat(partial.result.deletedSignalRowCount).isEqualTo(if (guarded) 0 else 25)
        assertThat(partial.cause).isInstanceOf(DynamoPricingDownrankWriteException::class.java)
        val writeException = partial.cause as DynamoPricingDownrankWriteException
        assertThat(writeException.tableName).isEqualTo(tableName)
        assertThat(writeException.attemptedCount).isEqualTo(30)
        assertThat(writeException.writtenCount).isEqualTo(25)
        assertThat(writeException.failedProductTokens).containsExactlyInAnyOrderElementsOf(partial.failedProductTokens)
        assertThat(writeException.cause).isSameAs(fatalCause)

        val remainingRows = if (guarded) initialRows else initialRows.filter { it.productToken in partial.failedProductTokens }
        assertThat(allPersistedSignalRows()).containsExactlyInAnyOrderElementsOf(remainingRows)
        assertThat(products).allSatisfy { productToken ->
            val failed = productToken in partial.failedProductTokens
            val expectedScore = if (guarded || failed) {
                PricingDownrankScores.EGREGIOUS_MSRP_SCORE
            } else {
                PricingDownrankScores.LIFTED_SCORE
            }
            assertThat(dynamoScore(productToken)).isEqualTo(expectedScore)
            if (guarded) {
                assertThat(dynamoValue(productToken, "ttl"))
                    .isEqualTo(RUN_TIME.plusDays(if (failed) 2 else 3).millis / 1000)
            }
        }
        assertRowsWritten(PricingDownrankRowsWrittenMetric.WriteType.ACTIVE, if (guarded) 25L else 0L)
        assertRowsWritten(PricingDownrankRowsWrittenMetric.WriteType.LIFTED, if (guarded) 0L else 25L)
        assertRowsWritten(PricingDownrankRowsWrittenMetric.WriteType.FAILED, 5L)
        assertRunCount(PricingDownrankSyncMetricMode.WRITE, PricingDownrankSyncMetricOutcome.PARTIAL_FAILURE, 1)
        val expectedErrors = listOf(
            "Incomplete pricing downrank DynamoDB write",
            "pricing_downrank_sync_partial_failure",
        )
        assertThat(TestErrorAppender.takeMessages()).containsExactlyInAnyOrderElementsOf(
            if (guarded) expectedErrors + "pricing_downrank_bad_run_guard_tripped" else expectedErrors,
        )

        failSecondBatch = false
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 100L)
        clock.setNow(RUN_TIME.plusDays(2))
        val retryOutcome = faultCoordinator.runDailySync()
        assertThat(retryOutcome).isInstanceOf(PricingDownrankDailySyncOutcome.Written::class.java)
        assertThat(allPersistedSignalRows()).isEmpty()
        for (productToken in products) {
            assertThat(dynamoScore(productToken)).isEqualTo(PricingDownrankScores.LIFTED_SCORE)
        }
    }

    @Test
    fun `WRITE mode inexact DynamoPricingDownrankWriteException propagates directly without deleting any drops`() {
        val brand = brandBuilderProvider.get().build()
        val productA = Token.generate<PRODUCT>()
        val productB = Token.generate<PRODUCT>()
        val priceA = createOverdueIssue(brand.token, productA, OVERDUE_BEFORE_PINNED)
        val priceB = createOverdueIssue(brand.token, productB, OVERDUE_BEFORE_PINNED)

        settingsMutator.writeSingleValue(PRICING_DOWNRANK_SYNC_MODE, PricingDownrankSyncMode.PRICING_DOWNRANK_SYNC_MODE_WRITE)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGED_PRODUCTS, 100L)
        settingsMutator.writeSingleValue(PRICING_DOWNRANK_BAD_RUN_MAX_CHANGE_PERCENT, 100L)

        coordinator.runDailySync()
        assertThat(allPersistedSignalRows()).hasSize(2)

        resolveIssue(priceA)
        resolveIssue(priceB)
        clock.setNow(RUN_TIME.plusDays(1))

        val inexactError = DynamoPricingDownrankWriteException(
            tableName = tableName,
            attemptedCount = 99,
            writtenCount = 1,
            failedProductTokens = setOf(productA),
            message = "inexact failure metadata",
        )
        val throwingWriter = FakePricingDownrankScoreWriter().apply {
            throwOnNextWrite { inexactError }
        }
        val failingCoordinator = PricingDownrankSyncCoordinator(
            transactor = transactor,
            syncService = syncService,
            signalSources = signalSources,
            scoreWriter = throwingWriter,
            settings = settings,
            clock = clock,
        )

        assertThatThrownBy {
            failingCoordinator.runDailySync()
        }.isSameAs(inexactError)

        assertThat(allPersistedSignalRows().map { it.productToken }).containsExactlyInAnyOrder(productA, productB)
        assertRunCount(PricingDownrankSyncMetricMode.WRITE, PricingDownrankSyncMetricOutcome.FAILED, 1)
        assertThat(TestErrorAppender.takeMessages()).containsExactly("pricing_downrank_sync_failed")
    }

    private fun createOverdueIssue(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        readyForActionsAt: DateTime,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        return priceHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = readyForActionsAt,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            productToken = productToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        ).single()
    }

    private fun resolveIssue(priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>) {
        transactor.callPrimary { session ->
            val dbRow = ProductUniverseProductOptionPriceQueries.findByTokens(session, listOf(priceToken)).single()
            dbRow.transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }
    }

    private fun allPersistedSignalRows(): List<PersistedSignalSnapshot> = transactor.callPrimaryReadOnly { session ->
        PricingDownrankProductSignalQueries.findAll(session).map { row ->
            PersistedSignalSnapshot(
                id = row.id.longValue(),
                productToken = row.productToken,
                brandToken = row.brandToken,
                signal = row.downrankSignal,
                score = row.score,
                version = row.version,
                firstFlaggedAt = row.firstFlaggedAt,
            )
        }
    }

    private fun assertRunCount(
        mode: PricingDownrankSyncMetricMode,
        outcome: PricingDownrankSyncMetricOutcome,
        count: Int,
    ) {
        assertThatMetric(PricingDownrankSyncRunMetric).withLabels(
            PricingDownrankSyncRunMetric.Labels.MODE withValue mode,
            PricingDownrankSyncRunMetric.Labels.OUTCOME withValue outcome,
        ).hasCountOf(count)
    }

    private fun assertRowsWritten(type: PricingDownrankRowsWrittenMetric.WriteType, count: Long) {
        assertThatMetric(PricingDownrankRowsWrittenMetric)
            .withLabels(PricingDownrankRowsWrittenMetric.Labels.WRITE_TYPE withValue type).hasValueOf(count)
    }

    private fun dynamoScore(productToken: Token<PRODUCT>): Long? = dynamoValue(productToken, "downranking_score")

    private fun dynamoValue(productToken: Token<PRODUCT>, key: String): Long? =
        dynamoDBClient.getItem(tableName, productKey(productToken))?.getLong(key)

    private fun productKey(productToken: Token<PRODUCT>): DynamoDBKey =
        DynamoDBKey(partition = PricingDownrankProductsTableDef.primaryKey.name to productToken.id)

    private fun sha256Hex(payload: String): String = HexFormat.of().formatHex(
        MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(StandardCharsets.UTF_8)),
    )
}

private data class PersistedSignalSnapshot(
    val id: Long,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val signal: PricingDownrankSignal,
    val score: Long,
    val version: Long,
    val firstFlaggedAt: DateTime,
)
