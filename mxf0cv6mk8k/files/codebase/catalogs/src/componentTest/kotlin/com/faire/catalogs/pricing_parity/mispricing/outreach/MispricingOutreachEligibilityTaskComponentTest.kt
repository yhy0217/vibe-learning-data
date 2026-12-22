package com.faire.catalogs.pricing_parity.mispricing.outreach
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.mispricing.outreach.service.MsrpMispricingResolutionOutreachEventParameters
import com.faire.catalogs.pricing_parity.mispricing.outreach.task.MispricingOutreachEligibilityTask
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.comms_planner.braze.eventsender.CompileAndSendToBrazeJob
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.FaireMoney
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.vendor.braze.BrazeEventName
import com.faire.vendor.braze.client_data.MsrpMispricingIssueType
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Component test for [MispricingOutreachEligibilityTask] exercised through the real Guice graph.
 *
 * Distinct from the unit-test counterpart in `src/test/` (which mocks every collaborator): this test
 * uses the production `BrazeEventSender`, [JobPublisher], and milestone client wiring, so it would
 * regress if the `CompileAndSendToBrazeJob` queue config is ever removed from
 * [com.faire.catalogs.pricing_parity.email.CatalogsBrazeEventSenderRegistryModule].
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingOutreachEligibilityTaskComponentTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var task: MispricingOutreachEligibilityTask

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

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var queueConfigs: Map<Class<out MqJob>, AmazonSqsQueueConfig<*>>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, 30L)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
        brand = testScenarioRunner.setup(testScenarioFactory).brand
    }

    @Test
    fun `doWork publishes CompileAndSendToBrazeJob with MSRP outreach params for an eligible brand`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            repeat(2) {
                priceFactory.create(
                    session = session,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productToken = productToken,
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime().minusDays(1),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                )
            }
        }

        task.doWork()

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(
            job.eventParametersJson,
            MsrpMispricingResolutionOutreachEventParameters::class.java,
        )
        assertThat(params.brandToken).isEqualTo(brand.token)
        assertThat(params.pendingIssueCount).isEqualTo(2L)
        assertThat(params.issueType).isEqualTo(MsrpMispricingIssueType.OVERPRICED)

        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED),
        ).isNotNull()
    }

    @Test
    fun `doWork publishes underpriced outreach params for a brand with only underpriced pending rows`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            repeat(2) {
                priceFactory.create(
                    session = session,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productToken = productToken,
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                    issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime().minusDays(1),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                )
            }
        }

        task.doWork()

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH)
        assertThat(job.brandToken).isEqualTo(brand.token)

        val params = gson.fromJson(
            job.eventParametersJson,
            MsrpMispricingResolutionOutreachEventParameters::class.java,
        )
        assertThat(params.pendingIssueCount).isEqualTo(2L)
        assertThat(params.issueType).isEqualTo(MsrpMispricingIssueType.UNDERPRICED)

        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.MISPRICING_OUTREACH_UNDERPRICED),
        ).isNotNull()
    }

    @Test
    fun `doWork publishes outreach when brand has only Amazon-sourced pending rows`() {
        val productToken = Token.generate<PRODUCT>()
        transactor.callPrimary { session ->
            repeat(2) {
                priceFactory.create(
                    session = session,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    productToken = productToken,
                    brandToken = brand.token,
                    referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD"),
                    source = ProductUniverseProductOptionPriceSource.AMAZON,
                    pageOptionToken = null,
                    canonicalCrawlToken = null,
                    capturedAt = clock.currentDateTime().minusDays(1),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                )
            }
        }

        task.doWork()

        val job = jobPublisher.takePublishedJobs<CompileAndSendToBrazeJob>().single()
        assertThat(job.eventName).isEqualTo(BrazeEventName.MSRP_MISPRICING_RESOLUTION_OUTREACH)
        assertThat(job.brandToken).isEqualTo(brand.token)
        assertThat(
            msrpEmailSendTrackingService.getLastSentAt(brand.token, MsrpEmailType.MISPRICING_OUTREACH_OVERPRICED),
        ).isNotNull()
    }

    @Test
    fun `CompileAndSendToBrazeJob is registered in the queue config map`() {
        assertThat(queueConfigs).containsKey(CompileAndSendToBrazeJob::class.java)
    }
}
