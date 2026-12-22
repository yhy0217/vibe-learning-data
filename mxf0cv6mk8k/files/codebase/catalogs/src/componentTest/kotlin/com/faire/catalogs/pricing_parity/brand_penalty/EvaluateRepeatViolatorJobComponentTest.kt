package com.faire.catalogs.pricing_parity.brand_penalty

import com.faire.brands.proto.ApplyBrandPenaltyRequest
import com.faire.brands.proto.BrandPenaltyReason
import com.faire.brands.proto.BrandPenaltySource
import com.faire.brands.proto.BrandPenaltyType
import com.faire.brands.proto.GetPenaltyHistoryRequest
import com.faire.brands.proto.RemoveBrandPenaltyRequest
import com.faire.catalogs.CatalogsAppConfig
import com.faire.catalogs.CatalogsModule.Companion.CATALOGS_APP_NAME
import com.faire.catalogs.CatalogsProductsPersistenceModule
import com.faire.catalogs.CatalogsSchemaValidatorModule
import com.faire.catalogs.persistence.NoopImageUpdater
import com.faire.catalogs.persistence.pricing_parity.CatalogsPricingParityPersistenceModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.brand_penalty.jobs.EvaluateRepeatViolatorJob
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.settings.RepeatViolatorSettings.REPEAT_VIOLATOR_PENALTY_ENABLED_261201
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.NoOpWireCacheUpdater
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCacheLocaleSpecificUpdater
import com.faire.core.jobqueue.JobRun
import com.faire.core.localization.LocalizableStringReadModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.images.ImageUpdater
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.config.ConfigModule
import misk.config.MiskConfig
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import wisp.deployment.TESTING

private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"
private const val WSP_STRIKE_THRESHOLD = 3
private const val BRANDS_UNAVAILABLE_MESSAGE = "brands service unavailable"

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class EvaluateRepeatViolatorJobComponentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            val config = MiskConfig.load<CatalogsAppConfig>(CATALOGS_APP_NAME, TESTING)
            install(ConfigModule.create(CATALOGS_APP_NAME, config))
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = config.web,
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(CatalogsSchemaValidatorModule)
            install(LocalizableStringReadModule)
            install(CatalogsProductsPersistenceModule)
            install(CatalogsPricingParityPersistenceModule)
            install(FakeBrandPenaltyRPCServiceClientModule)
            bind<WireAdapter>().to<UncachedWireAdapter>()
            bind<WireCacheLocaleSpecificUpdater>().to<NoOpWireCacheUpdater>()
            bind<ImageUpdater>().toInstance(NoopImageUpdater)
        }
    }

    @Inject
    private lateinit var handler: EvaluateRepeatViolatorJobHandler

    @Inject
    private lateinit var cycleService: BrandPricingIssuesCycleService

    @Inject
    private lateinit var brandPenaltyRPCServiceClient: FakeBrandPenaltyRPCServiceClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `closing a cycle publishes EvaluateRepeatViolatorJob for the brand`() {
        val cycleToken = openBatchCycle()
        createInvalidIssue()

        cycleService.closeBatchCycle(cycleToken, MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON)

        assertThat(jobPublisher.takePublishedJobs<EvaluateRepeatViolatorJob>())
            .containsExactly(EvaluateRepeatViolatorJob(brandToken = brandToken))
    }

    @Test
    fun `a close that writes nothing publishes no job`() {
        val cycleToken = openBatchCycle()
        createInvalidIssue()

        cycleService.closeBatchCycle(cycleToken, MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_SHADOW)

        assertThat(jobPublisher.takePublishedJobs<EvaluateRepeatViolatorJob>()).isEmpty()
    }

    @Test
    fun `a qualifying brand gets a repeat-violator penalty`() {
        val strikes = (WSP_STRIKE_THRESHOLD downTo 1).map { daysAgo ->
            seedClosedStrike(WSP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(daysAgo))
        }
        val newestStrike = strikes.last()

        val jobRun = handler.handle(EvaluateRepeatViolatorJob(brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(brandPenaltyRPCServiceClient.takeApplyPenaltyRequests()).containsExactly(
            ApplyBrandPenaltyRequest(
                brandToken = brandToken.id,
                penaltyType = BrandPenaltyType.SEARCH_DOWNRANK,
                reason = BrandPenaltyReason.WSP_REPEAT_VIOLATOR,
                source = BrandPenaltySource.CATALOGS_PRICING_PARITY,
                sourceRefs = strikes.map { it.cycleToken.id },
                evidenceAsOf = newestStrike.closedAt.millis,
                startsAt = clock.currentTimeMillis(),
                endsAt = null,
                idempotencyKey = "WSP_REPEAT_VIOLATOR:${newestStrike.cycleToken.id}:SEARCH_DOWNRANK",
            ),
        )
    }

    @Test
    fun `a brand below the threshold is not penalized`() {
        repeat(WSP_STRIKE_THRESHOLD - 1) { index ->
            seedClosedStrike(WSP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(index + 1))
        }
        seedClosedStrike(MSRP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(1))

        handler.handle(EvaluateRepeatViolatorJob(brandToken))

        assertThat(brandPenaltyRPCServiceClient.takeApplyPenaltyRequests()).isEmpty()
    }

    @Test
    fun `a penalty suppressed by a later removal completes the job without a new penalty`() {
        repeat(WSP_STRIKE_THRESHOLD) { index ->
            seedClosedStrike(WSP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(index + 1))
        }
        val removedPenalty = brandPenaltyRPCServiceClient.addPenalty(
            brandToken = brandToken,
            startsAt = clock.currentDateTime().minusDays(WSP_STRIKE_THRESHOLD + 1),
        )
        brandPenaltyRPCServiceClient.RemovePenalty().executeBlocking(
            RemoveBrandPenaltyRequest(
                penaltyToken = removedPenalty.token,
                removedBy = "ops",
                removalReason = "Violations cleared",
            ),
        )

        val jobRun = handler.handle(EvaluateRepeatViolatorJob(brandToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(brandPenaltyRPCServiceClient.takeApplyPenaltyRequests()).hasSize(1)
        val history = brandPenaltyRPCServiceClient.GetPenaltyHistory()
            .executeBlocking(GetPenaltyHistoryRequest(brandToken = brandToken.id))
        assertThat(history.penalties.map { it.token }).containsExactly(removedPenalty.token)
    }

    @Test
    fun `the setting off skips the brand without calling the brands service`() {
        settingsMutator.writeSingleValue(REPEAT_VIOLATOR_PENALTY_ENABLED_261201, false)
        repeat(WSP_STRIKE_THRESHOLD) { index ->
            seedClosedStrike(WSP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(index + 1))
        }

        val jobRun = handler.handle(EvaluateRepeatViolatorJob(brandToken))

        assertThat(jobRun.succeeded).isTrue()
        assertThat(brandPenaltyRPCServiceClient.takeApplyPenaltyRequests()).isEmpty()
    }

    @Test
    fun `a brands service failure fails the job so it is retried`() {
        repeat(WSP_STRIKE_THRESHOLD) { index ->
            seedClosedStrike(WSP_ENFORCEMENT, closedAt = clock.currentDateTime().minusDays(index + 1))
        }
        brandPenaltyRPCServiceClient.failAllCalls { IllegalStateException(BRANDS_UNAVAILABLE_MESSAGE) }

        assertThatThrownBy { handler.handle(EvaluateRepeatViolatorJob(brandToken)) }
            .hasMessage(BRANDS_UNAVAILABLE_MESSAGE)
    }

    private fun seedClosedStrike(program: PricingProgram, closedAt: DateTime): SeededStrike {
        val cycleToken = transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = program,
                windowStart = closedAt.minusDays(1),
                computedAt = closedAt,
                windowEnd = closedAt,
                closeReason = BrandPricingIssueCycleCloseReason.NO_ACTION,
                countAsViolation = true,
            ).token
        }
        return SeededStrike(cycleToken, closedAt)
    }

    private fun openBatchCycle(): Token<BRAND_PRICING_ISSUE_CYCLE> {
        val now = clock.currentDateTime()
        val run = MsrpViolationBatchRun(
            runId = "$DAG_ID/${now.millis}",
            runAt = now,
            ingestedAt = now,
            issueCount = 1,
            createdCount = 1,
        )
        val issue = MsrpMispricingIssue(
            brandToken = brandToken,
            productOptionToken = Token.generate<PRODUCT_OPTION>(),
            productToken = Token.generate<PRODUCT>(),
            referenceMsrpCents = REFERENCE_MSRP_CENTS,
            currency = CURRENCY,
            pageOptionToken = null,
            canonicalCrawlToken = null,
            capturedAt = now.minusDays(1),
            status = PENDING,
            rankingScore = null,
            isEgregious = true,
            sourceUrl = null,
            sellerRelationship = null,
            source = BRAND_WEBSITE,
            issueType = OVERPRICED,
            sourceProductOptionName = null,
        )
        return checkNotNull(cycleService.openCycleForBatch(brandToken, listOf(issue), DAG_ID, run))
    }

    private fun createInvalidIssue() {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = REFERENCE_MSRP_CENTS, currency = CURRENCY),
                source = BRAND_WEBSITE,
                issueType = OVERPRICED,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(1),
                status = INVALID,
                isEgregious = true,
                readyForActionsAt = null,
            )
        }
    }
}

private data class SeededStrike(
    val cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
    val closedAt: DateTime,
)
