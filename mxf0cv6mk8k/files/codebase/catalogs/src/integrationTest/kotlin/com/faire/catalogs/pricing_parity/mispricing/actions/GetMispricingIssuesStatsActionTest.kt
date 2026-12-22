package com.faire.catalogs.pricing_parity.mispricing.actions
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_POST_DEADLINE_NUDGE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetMispricingIssuesStatsActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        brand = testScenarioRunner.setup(testScenarioFactory).brand
        settingsMutator.writeSingleValue(PENDING_PRICE_LOOKBACK_DAYS, PENDING_PRICE_LOOKBACK_DAYS_VALUE)
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE)
        settingsMutator.writeSingleValue(EGREGIOUS_POST_DEADLINE_NUDGE_DAYS, EGREGIOUS_POST_DEADLINE_NUDGE_DAYS_VALUE)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, false)
    }

    @Test
    fun `returns zero counts when brand has no rows`() {
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(0L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
    }

    @Test
    fun `leaves editor counts unset when the request has no geoConstraint`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(1L)
        assertThat(response.atRiskProductCount).isNull()
        assertThat(response.lowMarginProductCount).isNull()
        assertThat(response.lowMarginThresholdPercent).isNull()
    }

    @Test
    fun `counts PENDING rows within the lookback window`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(1L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
    }

    @Test
    fun `counts REVIEW_REQUIRED rows within the lookback window`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(0L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(1L)
    }

    @Test
    fun `ignores rows captured before the lookback cutoff`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(31),
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(31),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(0L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
    }

    @Test
    fun `leaves enforcement fields unset when egregious enforcement setting is disabled`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(1L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
        assertThat(response.egregiousIssuesCount).isNull()
        assertThat(response.egregiousProductCount).isNull()
        assertThat(response.nonEgregiousIssuesCount).isNull()
        assertThat(response.egregiousResolutionDueAt).isNull()
        assertThat(response.appealUnderReviewIssuesCount).isNull()
        assertThat(response.allEgregiousIssuesPastDeadline).isNull()
        assertThat(response.egregiousPostDeadlineNudgeActive).isNull()
        assertThat(response.egregiousPreDeadlineProductCount).isNull()
        assertThat(response.egregiousPostDeadlineProductCount).isNull()
        assertThat(response.downrankedProductCount).isNull()
        assertThat(response.egregiousPreDeadlineOptionCount).isNull()
        assertThat(response.egregiousPostDeadlineOptionCount).isNull()
        assertThat(response.downrankedOptionCount).isNull()
    }

    @Test
    fun `splits egregious products by deadline and counts downranked products`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val pastDeadlineReadyForActionsAt = clock.currentDateTime().minusDays(11)
        createEgregiousIssue(count = 2, readyForActionsAt = clock.currentDateTime().minusDays(1))
        createEgregiousIssue(readyForActionsAt = null)
        createEgregiousIssue(readyForActionsAt = pastDeadlineReadyForActionsAt)
        createEgregiousIssue(
            readyForActionsAt = pastDeadlineReadyForActionsAt,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        createEgregiousIssue(readyForActionsAt = pastDeadlineReadyForActionsAt, isEgregious = false)
        createEgregiousIssue(readyForActionsAt = pastDeadlineReadyForActionsAt, brandToken = Token.generate())

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(GetMispricingIssuesStatsRequest(brandToken = brand.token.id))

        with(response) {
            assertThat(egregiousPreDeadlineProductCount).isEqualTo(2L)
            assertThat(egregiousPostDeadlineProductCount).isEqualTo(1L)
            assertThat(downrankedProductCount).isEqualTo(2L)
        }
    }

    @Test
    fun `counts distinct options by deadline and downranked options, not rows`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val pastDeadlineReadyForActionsAt = clock.currentDateTime().minusDays(11)
        val preDeadlineReadyForActionsAt = clock.currentDateTime().minusDays(1)
        val product = Token.generate<PRODUCT>()
        val repeatedOption = Token.generate<PRODUCT_OPTION>()
        val otherOption = Token.generate<PRODUCT_OPTION>()
        createEgregiousIssue(
            readyForActionsAt = pastDeadlineReadyForActionsAt,
            productToken = product,
            productOptionTokens = listOf(repeatedOption, repeatedOption, otherOption),
        )
        createEgregiousIssue(
            readyForActionsAt = preDeadlineReadyForActionsAt,
            productToken = product,
            productOptionTokens = listOf(repeatedOption, repeatedOption),
        )

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(GetMispricingIssuesStatsRequest(brandToken = brand.token.id))

        with(response) {
            assertThat(egregiousPreDeadlineOptionCount).isEqualTo(1L)
            assertThat(egregiousPostDeadlineOptionCount).isEqualTo(2L)
            assertThat(downrankedOptionCount).isEqualTo(2L)
            assertThat(downrankedProductCount).isEqualTo(1L)
        }
    }

    @Test
    fun `downranked product count ignores the requested issue type while the deadline split applies it`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        createEgregiousIssue(
            readyForActionsAt = clock.currentDateTime().minusDays(11),
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(
            GetMispricingIssuesStatsRequest(brandToken = brand.token.id, issueType = IssueType.OVERPRICED),
        )

        with(response) {
            assertThat(egregiousPostDeadlineProductCount).isEqualTo(0L)
            assertThat(downrankedProductCount).isEqualTo(1L)
        }
    }

    @Test
    fun `uses the open MSRP cycle's stored deadline for the deadline split and the downranked count`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val readyForActionsAt = clock.currentDateTime().minusDays(11)
        createEgregiousIssue(readyForActionsAt = readyForActionsAt)
        cycleTestHelper.createOpenMsrpCycle(
            brand.token,
            windowStart = readyForActionsAt,
            actionDeadlineAt = clock.currentDateTime().plusDays(3),
        )

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(GetMispricingIssuesStatsRequest(brandToken = brand.token.id))

        with(response) {
            assertThat(egregiousPreDeadlineProductCount).isEqualTo(1L)
            assertThat(egregiousPostDeadlineProductCount).isEqualTo(0L)
            assertThat(downrankedProductCount).isEqualTo(0L)
        }
    }

    @Test
    fun `returns enforcement stats when egregious enforcement setting is enabled`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val agedCapturePreDeadlineReadyForActionsAt = clock.currentDateTime().minusDays(4)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(31),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = agedCapturePreDeadlineReadyForActionsAt,
        )
        val inWindowEgregiousReadyForActionsAt = clock.currentDateTime().minusDays(1)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = inWindowEgregiousReadyForActionsAt,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = false,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = null,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(31),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = false,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(31),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate<BRAND>(),
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            isEgregious = true,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(4L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
        assertThat(response.egregiousIssuesCount).isEqualTo(2L)
        assertThat(response.egregiousProductCount).isEqualTo(2L)
        assertThat(response.nonEgregiousIssuesCount).isEqualTo(2L)
        assertThat(response.egregiousResolutionDueAt).isEqualTo(
            inWindowEgregiousReadyForActionsAt.plusDays(EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE.toInt()).millis,
        )
        assertThat(response.appealUnderReviewIssuesCount).isEqualTo(1L)
        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
        assertThat(response.egregiousPostDeadlineNudgeActive).isFalse()
    }

    @Test
    fun `allEgregiousIssuesPastDeadline is true when every egregious pending issue is past its deadline`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 2,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(11),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.allEgregiousIssuesPastDeadline).isTrue()
    }

    @Test
    fun `allEgregiousIssuesPastDeadline is false when any egregious pending issue is before its deadline`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(11),
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
    }

    @Test
    fun `uses the open MSRP cycle's stored deadline for the due date and the past-deadline flags`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val readyForActionsAt = clock.currentDateTime().minusDays(11)
        val storedDeadline = clock.currentDateTime().plusDays(3)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousResolutionDueAt).isEqualTo(storedDeadline.millis)
        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
        assertThat(response.egregiousPostDeadlineNudgeActive).isFalse()
    }

    @Test
    fun `uses the stored deadline for the due date when the extended brand's issues were captured before the lookback`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val readyForActionsAt = clock.currentDateTime().minusDays(20)
        val storedDeadline = clock.currentDateTime().plusDays(3)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(45),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
        cycleTestHelper.createOpenMsrpCycle(brand.token, windowStart = readyForActionsAt, actionDeadlineAt = storedDeadline)
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(1L)
        assertThat(response.egregiousResolutionDueAt).isEqualTo(storedDeadline.millis)
        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
    }

    @Test
    fun `allEgregiousIssuesPastDeadline is false when an egregious pending issue has no readyForActionsAt`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(11),
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
    }

    @Test
    fun `counts an egregious issue past its deadline with the nudge still active`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(35),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(20),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(1L)
        assertThat(response.egregiousProductCount).isEqualTo(1L)
        assertThat(response.allEgregiousIssuesPastDeadline).isTrue()
        assertThat(response.egregiousPostDeadlineNudgeActive).isTrue()
    }

    @Test
    fun `keeps counting an egregious issue long past its deadline with the nudge inactive`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime().minusDays(60),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(45),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(1L)
        assertThat(response.egregiousProductCount).isEqualTo(1L)
        assertThat(response.allEgregiousIssuesPastDeadline).isTrue()
        assertThat(response.egregiousPostDeadlineNudgeActive).isFalse()
    }

    @Test
    fun `egregiousPostDeadlineNudgeActive is false when the most recent past-deadline cohort is older than the nudge window`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(30),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(1L)
        assertThat(response.allEgregiousIssuesPastDeadline).isTrue()
        assertThat(response.egregiousPostDeadlineNudgeActive).isFalse()
    }

    @Test
    fun `egregiousPostDeadlineNudgeActive re-activates when a newer cohort crosses its deadline`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(30),
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(12),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.allEgregiousIssuesPastDeadline).isTrue()
        assertThat(response.egregiousPostDeadlineNudgeActive).isTrue()
    }

    @Test
    fun `egregiousPostDeadlineNudgeActive is false when the egregious issue has not reached its deadline`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(2),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(1L)
        assertThat(response.allEgregiousIssuesPastDeadline).isFalse()
        assertThat(response.egregiousPostDeadlineNudgeActive).isFalse()
    }

    @Test
    fun `egregious product count is distinct when one product has multiple egregious options`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        val productToken = Token.generate<PRODUCT>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 2,
            productToken = productToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.egregiousIssuesCount).isEqualTo(2L)
        assertThat(response.egregiousProductCount).isEqualTo(1L)
    }

    @Test
    fun `restricts counts to the requested issue type`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 2,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        val unfiltered = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(GetMispricingIssuesStatsRequest(brandToken = brand.token.id))
        val overpriced = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(
                GetMispricingIssuesStatsRequest(brandToken = brand.token.id, issueType = IssueType.OVERPRICED),
            )
        val underpriced = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(
                GetMispricingIssuesStatsRequest(brandToken = brand.token.id, issueType = IssueType.UNDERPRICED),
            )

        assertThat(unfiltered.pendingIssuesCount).isEqualTo(3L)
        assertThat(overpriced.pendingIssuesCount).isEqualTo(2L)
        assertThat(underpriced.pendingIssuesCount).isEqualTo(1L)
    }

    @Test
    fun `issue type filter applies to enforcement stats`() {
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            readyForActionsAt = clock.currentDateTime().minusDays(1),
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        val unfiltered = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(GetMispricingIssuesStatsRequest(brandToken = brand.token.id))
        val overpriced = catalogsRPCServiceClient.GetMispricingIssuesStats()
            .executeBlocking(
                GetMispricingIssuesStatsRequest(brandToken = brand.token.id, issueType = IssueType.OVERPRICED),
            )

        assertThat(unfiltered.egregiousIssuesCount).isEqualTo(1L)
        assertThat(unfiltered.egregiousProductCount).isEqualTo(1L)
        assertThat(unfiltered.egregiousResolutionDueAt).isNotNull()
        assertThat(overpriced.egregiousIssuesCount).isEqualTo(0L)
        assertThat(overpriced.egregiousProductCount).isEqualTo(0L)
        assertThat(overpriced.egregiousResolutionDueAt).isNull()
    }

    @Test
    fun `includes Amazon-sourced rows in counts`() {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        )
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            count = 1,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )
        val request = GetMispricingIssuesStatsRequest(brandToken = brand.token.id)

        val response = catalogsRPCServiceClient.GetMispricingIssuesStats().executeBlocking(request)

        assertThat(response.pendingIssuesCount).isEqualTo(2L)
        assertThat(response.reviewRequiredIssuesCount).isEqualTo(0L)
    }

    private fun createEgregiousIssue(
        readyForActionsAt: DateTime?,
        count: Int = 1,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        isEgregious: Boolean = true,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        brandToken: Token<BRAND> = brand.token,
        productToken: Token<PRODUCT> = Token.generate(),
        productOptionTokens: List<Token<PRODUCT_OPTION>>? = null,
    ) {
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            count = count,
            productToken = productToken,
            productOptionTokens = productOptionTokens,
            capturedAt = clock.currentDateTime(),
            status = status,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
            issueType = issueType,
        )
    }
}

private const val PENDING_PRICE_LOOKBACK_DAYS_VALUE = 30L
private const val EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE = 10L
private const val EGREGIOUS_POST_DEADLINE_NUDGE_DAYS_VALUE = 14L
