package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.brand.createBrand
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.BrandPricingIssueCycleCloseReason
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.MsrpViolationBatchRun
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.INVALID
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.CloseBrandPricingIssueCycleJob
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.settings.PricingResolutionSettings.BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpBatchCycleCloseMode
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DAG_ID = "mq_mispricing_targeting_policy"
private const val REFERENCE_MSRP_CENTS = 1000L
private const val CURRENCY = "USD"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class CloseBrandPricingIssueCycleJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var handler: CloseBrandPricingIssueCycleJobHandler

    @Inject
    private lateinit var service: BrandPricingIssuesCycleService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = serviceEventFixture.createBrand().token
    }

    @Test
    fun `handle closes a due batch-opened cycle when on`() {
        settingsMutator.writeSingleValue(
            BRAND_PRICING_ISSUE_CYCLE_CLOSE_MODE,
            MsrpBatchCycleCloseMode.MSRP_BATCH_CYCLE_CLOSE_MODE_ON,
        )
        val cycleToken = openBatchCycleWithRejectedRow()

        val jobRun = handler.handle(CloseBrandPricingIssueCycleJob(cycleToken = cycleToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(closeReason(cycleToken)).isEqualTo(BrandPricingIssueCycleCloseReason.NO_VIOLATIONS)
    }

    @Test
    fun `handle leaves the cycle open when off`() {
        val cycleToken = openBatchCycleWithRejectedRow()

        val jobRun = handler.handle(CloseBrandPricingIssueCycleJob(cycleToken = cycleToken))

        assertThat(jobRun).isEqualTo(JobRun.done())
        assertThat(closeReason(cycleToken)).isNull()
    }

    private fun openBatchCycleWithRejectedRow(): Token<BRAND_PRICING_ISSUE_CYCLE> {
        val now = clock.currentDateTime()
        val capturedAt = now.minusDays(1)
        val run = MsrpViolationBatchRun(
            runId = "$DAG_ID/${now.millis}",
            runAt = now,
            ingestedAt = now,
            issueCount = 1,
            createdCount = 1,
        )
        val cycleToken = service.openCycleForBatch(brandToken, listOf(batchIssue(capturedAt)), DAG_ID, run)!!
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
                capturedAt = capturedAt,
                status = INVALID,
                isEgregious = true,
            )
        }
        return cycleToken
    }

    private fun batchIssue(capturedAt: DateTime): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = brandToken,
        productOptionToken = Token.generate<PRODUCT_OPTION>(),
        productToken = Token.generate<PRODUCT>(),
        referenceMsrpCents = REFERENCE_MSRP_CENTS,
        currency = CURRENCY,
        pageOptionToken = null,
        canonicalCrawlToken = null,
        capturedAt = capturedAt,
        status = PENDING,
        rankingScore = null,
        isEgregious = true,
        sourceUrl = null,
        sellerRelationship = null,
        source = BRAND_WEBSITE,
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )

    private fun closeReason(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>): BrandPricingIssueCycleCloseReason? {
        return transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, cycleToken).closeReason
        }
    }
}
