package com.faire.catalogs.pricing_parity.banners
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerHideJob
import com.faire.catalogs.pricing_parity.banners.jobs.MsrpEgregiousPricingAlertBannerShowJob
import com.faire.catalogs.pricing_parity.banners.task.MsrpEgregiousPricingAlertBannerReconciliationTask
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629
import com.faire.proto.data.FaireMoney
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEgregiousPricingAlertBannerReconciliationTaskTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: MsrpEgregiousPricingAlertBannerReconciliationTask

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, 14L)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629, true)
    }

    @Test
    fun `enqueues a SHOW job for an enforcement-enabled brand with active egregious issues`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )

        task.doWork()

        val jobs = jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()
        assertThat(jobs.flatMap { it.brandTokens }).containsExactly(brandToken)
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue SHOW when enforcement is disabled for the brand`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        createPendingIssue(
            brandToken = Token.generate(),
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue SHOW when global alert is disabled for the brand`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629, false)
        createPendingIssue(
            brandToken = Token.generate(),
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue when only non-egregious issues are pending`() {
        createPendingIssue(
            brandToken = Token.generate(),
            isEgregious = false,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue when there are no pending egregious issues`() {
        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue SHOW when remaining egregious issues are past the resolution deadline`() {
        val brandToken = Token.generate<BRAND>()
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(20),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>().flatMap { it.brandTokens })
            .containsExactly(brandToken)
    }

    @Test
    fun `enqueues SHOW for a brand whose open MSRP cycle's stored deadline is still ahead`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brandToken,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>().flatMap { it.brandTokens })
            .containsExactly(brandToken)
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `enqueues SHOW for an extended brand whose issues were captured before the lookback`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brandToken,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>().flatMap { it.brandTokens })
            .containsExactly(brandToken)
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `enqueues HIDE for an extended brand whose issues captured before the lookback are past its deadline`() {
        val brandToken = Token.generate<BRAND>()
        val readyForActionsAt = clock.currentDateTime().minusDays(30)
        createPendingIssue(
            brandToken = brandToken,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = brandToken,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().minusDays(1),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>().flatMap { it.brandTokens })
            .containsExactly(brandToken)
    }

    @Test
    fun `ignores an extended brand's old issue stamped before its own cycle but after another brand's`() {
        val earlierCycleBrandToken = Token.generate<BRAND>()
        val laterCycleBrandToken = Token.generate<BRAND>()
        val earlierWindowStart = clock.currentDateTime().minusDays(20)
        val laterWindowStart = clock.currentDateTime().minusDays(10)
        createPendingIssue(
            brandToken = earlierCycleBrandToken,
            isEgregious = true,
            readyForActionsAt = earlierWindowStart,
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        createPendingIssue(
            brandToken = laterCycleBrandToken,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(15),
            capturedAt = clock.currentDateTime().minusDays(45),
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = earlierCycleBrandToken,
            windowStart = earlierWindowStart,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )
        cycleTestHelper.createOpenMsrpCycle(
            brandToken = laterCycleBrandToken,
            windowStart = laterWindowStart,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>().flatMap { it.brandTokens })
            .containsExactly(earlierCycleBrandToken)
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    @Test
    fun `does not enqueue when pending egregious issues aged out of the lookback window`() {
        createPendingIssue(
            brandToken = Token.generate(),
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
            capturedAt = clock.currentDateTime().minusDays(40),
        )

        task.doWork()

        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerShowJob>()).isEmpty()
        assertThat(jobPublisher.publishedJobs<MsrpEgregiousPricingAlertBannerHideJob>()).isEmpty()
    }

    private fun createPendingIssue(
        brandToken: Token<BRAND>,
        isEgregious: Boolean,
        readyForActionsAt: DateTime? = null,
        capturedAt: DateTime = clock.currentDateTime().minusDays(1),
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = Token.generate<PRODUCT>(),
                brandToken = brandToken,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = isEgregious,
                readyForActionsAt = readyForActionsAt,
            )
        }
    }
}
