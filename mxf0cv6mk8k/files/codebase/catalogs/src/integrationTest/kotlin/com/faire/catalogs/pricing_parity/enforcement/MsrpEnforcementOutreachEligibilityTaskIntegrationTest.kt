package com.faire.catalogs.pricing_parity.enforcement
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.enforcement.jobs.SendMsrpEnforcementEmailJob
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementEmailType.OUTREACH
import com.faire.catalogs.pricing_parity.enforcement.task.MsrpEnforcementOutreachEligibilityTask
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementOutreachEligibilityTaskIntegrationTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: MsrpEnforcementOutreachEligibilityTask

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var msrpEmailSendTrackingService: MsrpEmailSendTrackingService

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        jobPublisher.clearAllJobs()
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS, 2L)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        brand = testScenarioRunner.setup(testScenarioFactory).brand
    }

    @Test
    fun `doWork fans out a SendMsrpEnforcementEmailJob for an eligible brand`() {
        createEgregiousPendingIssue()

        task.doWork()

        val job = jobPublisher.takePublishedJobs<SendMsrpEnforcementEmailJob>().single()
        assertThat(job.brandToken).isEqualTo(brand.token)
        assertThat(job.emailType).isEqualTo(OUTREACH)
    }

    @Test
    fun `doWork is idempotent - does not fan out a job for a brand already sent within the cap`() {
        createEgregiousPendingIssue()
        // Simulate a prior outreach send already recorded within the cap window — e.g. an earlier daily run (9:00)
        // already sent, so the 10:00 / 11:00 retry runs must not re-enqueue.
        msrpEmailSendTrackingService.stampSend(brand.token, MsrpEmailType.ENFORCEMENT_OUTREACH, clock.currentDateTime())

        task.doWork()

        assertThat(jobPublisher.takePublishedJobs<SendMsrpEnforcementEmailJob>()).isEmpty()
    }

    @Test
    fun `doWork fans out a job for Amazon-sourced egregious issues`() {
        createEgregiousPendingIssue(source = ProductUniverseProductOptionPriceSource.AMAZON)

        task.doWork()

        val job = jobPublisher.takePublishedJobs<SendMsrpEnforcementEmailJob>().single()
        assertThat(job.brandToken).isEqualTo(brand.token)
        assertThat(job.emailType).isEqualTo(OUTREACH)
    }

    private fun createEgregiousPendingIssue(
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ) {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                source = source,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime().minusDays(1),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                isEgregious = true,
            )
        }
    }
}
