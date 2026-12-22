package com.faire.catalogs.pricing_parity.enforcement

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedback
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher.DownrankEligibleProduct
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val DEADLINE_DAYS = 14
private val NOW = DateTime.parse("2026-06-01T00:00:00.000Z")
private val PAST_DEADLINE_READY_FOR_ACTIONS_AT = NOW.minusDays(20)
private val NOT_YET_DUE_READY_FOR_ACTIONS_AT = NOW.minusDays(5)
private val AFTER_DEADLINE = NOW.minusDays(4)
private val BEFORE_DEADLINE = NOW.minusDays(8)
private val STORED_DEADLINE = NOW.plusDays(3)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpDownrankEligibilityFetcherTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var fetcher: MsrpDownrankEligibilityFetcher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var priceHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var feedbackFactory: DbCatalogMispricingResolutionFeedback.Factory

    @Inject
    private lateinit var feedbackIssueFactory: DbCatalogMispricingResolutionFeedbackIssue.Factory

    @Inject
    private lateinit var appealFactory: DbCatalogMsrpViolationAppeal.Factory

    @Inject
    private lateinit var cycleFactory: DbBrandPricingIssueCycle.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, DEADLINE_DAYS.toLong())
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `product selection keeps overdue pending and after-deadline appeals but drops before-deadline appeals`() {
        val pendingOverdueNoAppealBrand = brandBuilderProvider.get().build()
        val afterDeadlineAppealBrand = brandBuilderProvider.get().build()
        val beforeDeadlineAppealBrand = brandBuilderProvider.get().build()
        val notYetDueBrand = brandBuilderProvider.get().build()
        val nonEgregiousBrand = brandBuilderProvider.get().build()

        val pendingOverdue: Token<PRODUCT> = Token.generate()
        val appealedAfterDeadline: Token<PRODUCT> = Token.generate()
        val appealedBeforeDeadline: Token<PRODUCT> = Token.generate()
        val notYetPastDeadline: Token<PRODUCT> = Token.generate()
        val nonEgregiousOverdue: Token<PRODUCT> = Token.generate()

        createRow(
            productToken = pendingOverdue,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = pendingOverdueNoAppealBrand.token,
        )
        val appealedAfterPrice = createRow(
            productToken = appealedAfterDeadline,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = afterDeadlineAppealBrand.token,
        )
        val appealedBeforePrice = createRow(
            productToken = appealedBeforeDeadline,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = beforeDeadlineAppealBrand.token,
        )
        createRow(
            productToken = notYetPastDeadline,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = NOT_YET_DUE_READY_FOR_ACTIONS_AT,
            brandToken = notYetDueBrand.token,
        )
        createRow(
            productToken = nonEgregiousOverdue,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            isEgregious = false,
            brandToken = nonEgregiousBrand.token,
        )

        linkAppeal(
            priceToken = appealedAfterPrice,
            appealCreatedAt = AFTER_DEADLINE,
            brandToken = afterDeadlineAppealBrand.token,
            userToken = afterDeadlineAppealBrand.ownerUserToken!!,
        )
        linkAppeal(
            priceToken = appealedBeforePrice,
            appealCreatedAt = BEFORE_DEADLINE,
            brandToken = beforeDeadlineAppealBrand.token,
            userToken = beforeDeadlineAppealBrand.ownerUserToken!!,
        )

        assertThat(eligibleProducts(pendingOverdueNoAppealBrand.token)).containsExactly(pendingOverdue)
        assertThat(eligibleProducts(afterDeadlineAppealBrand.token)).containsExactly(appealedAfterDeadline)
        assertThat(eligibleProducts(beforeDeadlineAppealBrand.token)).isEmpty()
        assertThat(eligibleProducts(notYetDueBrand.token)).isEmpty()
        assertThat(eligibleProducts(nonEgregiousBrand.token)).isEmpty()
    }

    @Test
    fun `brand-wide open appeal shields overdue pending detections without a per-issue appeal link`() {
        val pendingOverdue: Token<PRODUCT> = Token.generate()
        val appealedProduct: Token<PRODUCT> = Token.generate()

        createRow(pendingOverdue, ProductUniverseProductOptionPriceStatus.PENDING, PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        val appealedPrice = createRow(
            appealedProduct,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            PAST_DEADLINE_READY_FOR_ACTIONS_AT,
        )
        linkAppeal(appealedPrice, appealCreatedAt = BEFORE_DEADLINE)

        assertThat(eligibleProducts(brand.token)).isEmpty()
    }

    @Test
    fun `brand selection includes brands with an eligible product and excludes brands with only protected appeals`() {
        val otherBrand = brandBuilderProvider.get().build()

        createRow(Token.generate(), ProductUniverseProductOptionPriceStatus.PENDING, PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        val otherBrandAppealedPrice = createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = otherBrand.token,
        )
        linkAppeal(
            priceToken = otherBrandAppealedPrice,
            appealCreatedAt = BEFORE_DEADLINE,
            brandToken = otherBrand.token,
            userToken = otherBrand.ownerUserToken!!,
        )

        val eligibleBrands = eligibleBrands()

        assertThat(eligibleBrands).contains(brand.token)
        assertThat(eligibleBrands).doesNotContain(otherBrand.token)
    }

    @Test
    fun `a stored deadline on the open MSRP cycle keeps its overdue rows eligible only once it passes`() {
        val productInCycle: Token<PRODUCT> = Token.generate()
        createRow(productInCycle, ProductUniverseProductOptionPriceStatus.PENDING, PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        createOpenCycle(windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT, actionDeadlineAt = STORED_DEADLINE)

        assertThat(eligibleProducts(brand.token)).isEmpty()
        assertThat(eligibleProducts(brand.token, now = STORED_DEADLINE)).containsExactly(productInCycle)
    }

    @Test
    fun `a stored deadline earlier than a row's own window keeps it eligible only once its own window passes`() {
        val productInCycle: Token<PRODUCT> = Token.generate()
        createRow(productInCycle, ProductUniverseProductOptionPriceStatus.PENDING, NOT_YET_DUE_READY_FOR_ACTIONS_AT)
        createOpenCycle(windowStart = NOT_YET_DUE_READY_FOR_ACTIONS_AT, actionDeadlineAt = NOW.minusDays(1))

        assertThat(eligibleProducts(brand.token)).isEmpty()
        assertThat(eligibleProducts(brand.token, now = NOW.plusDays(9))).containsExactly(productInCycle)
    }

    @Test
    fun `rows stamped before the open cycle keep their own deadline`() {
        val olderWaveProduct: Token<PRODUCT> = Token.generate()
        val currentWaveProduct: Token<PRODUCT> = Token.generate()
        val currentWaveReadyForActionsAt = NOW.minusDays(DEADLINE_DAYS + 1)
        createRow(
            olderWaveProduct,
            ProductUniverseProductOptionPriceStatus.PENDING,
            PAST_DEADLINE_READY_FOR_ACTIONS_AT.minusDays(60),
        )
        createRow(currentWaveProduct, ProductUniverseProductOptionPriceStatus.PENDING, currentWaveReadyForActionsAt)
        createOpenCycle(windowStart = currentWaveReadyForActionsAt, actionDeadlineAt = STORED_DEADLINE)

        assertThat(eligibleProducts(brand.token)).containsExactly(olderWaveProduct)
    }

    @Test
    fun `a stored deadline on an open cycle of another program is ignored`() {
        val product: Token<PRODUCT> = Token.generate()
        createRow(product, ProductUniverseProductOptionPriceStatus.PENDING, PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        createOpenCycle(
            windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            actionDeadlineAt = STORED_DEADLINE,
            program = WSP_ENFORCEMENT,
        )

        assertThat(eligibleProducts(brand.token)).containsExactly(product)
    }

    @Test
    fun `brand selection honors each brand's stored deadline`() {
        val extendedBrand = brandBuilderProvider.get().build()
        createRow(Token.generate(), ProductUniverseProductOptionPriceStatus.PENDING, PAST_DEADLINE_READY_FOR_ACTIONS_AT)
        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = extendedBrand.token,
        )
        createOpenCycle(
            windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            actionDeadlineAt = STORED_DEADLINE,
            brandToken = extendedBrand.token,
        )

        val eligibleBrands = eligibleBrands()

        assertThat(eligibleBrands).contains(brand.token)
        assertThat(eligibleBrands).doesNotContain(extendedBrand.token)
    }

    @Test
    fun `findOpenAppealSubmittedAtByBrandTokens returns the open appeal created at per brand ignoring decided appeals`() {
        val otherBrand = brandBuilderProvider.get().build()
        val priceToken = createRow(
            Token.generate(),
            ProductUniverseProductOptionPriceStatus.APPEALED,
            PAST_DEADLINE_READY_FOR_ACTIONS_AT,
        )
        val otherBrandPriceToken = createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = otherBrand.token,
        )
        linkAppeal(priceToken, appealCreatedAt = BEFORE_DEADLINE, decision = CatalogMsrpAppealDecision.REJECTED)
        linkAppeal(priceToken, appealCreatedAt = AFTER_DEADLINE)
        linkAppeal(
            priceToken = otherBrandPriceToken,
            appealCreatedAt = BEFORE_DEADLINE,
            brandToken = otherBrand.token,
            userToken = otherBrand.ownerUserToken!!,
        )

        val submittedAt = transactor.callPrimaryReadOnly { session ->
            MsrpViolationAppealQueries.findOpenAppealSubmittedAtByBrandTokens(
                session = session,
                brandTokens = setOf(brand.token, otherBrand.token),
            )
        }

        assertThat(submittedAt).containsOnly(
            entry(brand.token, AFTER_DEADLINE),
            entry(otherBrand.token, BEFORE_DEADLINE),
        )
    }

    @Test
    fun `findOpenAppealSubmittedAtByBrandTokens returns empty when no brand tokens are provided`() {
        val submittedAt = transactor.callPrimaryReadOnly { session ->
            MsrpViolationAppealQueries.findOpenAppealSubmittedAtByBrandTokens(
                session = session,
                brandTokens = setOf(),
            )
        }

        assertThat(submittedAt).isEmpty()
    }

    @Test
    fun `findDownrankEligibleProducts returns eligible products with brands across brands and deduplicates options`() {
        val brandA = brandBuilderProvider.get().build()
        val brandB = brandBuilderProvider.get().build()
        val brandC = brandBuilderProvider.get().build()

        val brandAProduct1 = Token.generate<PRODUCT>()
        val brandAProduct2 = Token.generate<PRODUCT>()
        val brandBProduct1 = Token.generate<PRODUCT>()
        val brandBProduct2 = Token.generate<PRODUCT>()

        createRow(
            productToken = brandAProduct1,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = brandAProduct1,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = brandAProduct2,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = brandAProduct2,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = NOT_YET_DUE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = NOT_YET_DUE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            isEgregious = false,
            brandToken = brandA.token,
        )
        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = null,
            brandToken = brandA.token,
        )

        createRow(
            productToken = brandBProduct1,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandB.token,
        )
        val brandBAppealedPrice = createRow(
            productToken = brandBProduct2,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandB.token,
        )
        linkAppeal(
            priceToken = brandBAppealedPrice,
            appealCreatedAt = AFTER_DEADLINE,
            brandToken = brandB.token,
            userToken = brandB.ownerUserToken!!,
        )

        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandC.token,
        )
        val brandCAppealedPrice = createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandC.token,
        )
        linkAppeal(
            priceToken = brandCAppealedPrice,
            appealCreatedAt = BEFORE_DEADLINE,
            brandToken = brandC.token,
            userToken = brandC.ownerUserToken!!,
        )

        val result = eligibleProductsWithBrands()

        assertThat(result).containsExactlyInAnyOrder(
            DownrankEligibleProduct(productToken = brandAProduct1, brandToken = brandA.token),
            DownrankEligibleProduct(productToken = brandAProduct2, brandToken = brandA.token),
            DownrankEligibleProduct(productToken = brandBProduct1, brandToken = brandB.token),
            DownrankEligibleProduct(productToken = brandBProduct2, brandToken = brandB.token),
        )
        assertThat(eligibleProducts(brandA.token)).containsExactlyInAnyOrder(brandAProduct1, brandAProduct2)
        assertThat(eligibleProducts(brandB.token)).containsExactlyInAnyOrder(brandBProduct1, brandBProduct2)
        assertThat(eligibleProducts(brandC.token)).isEmpty()
        assertThat(eligibleBrands()).containsExactlyInAnyOrder(brandA.token, brandB.token)
    }

    @Test
    fun `findDownrankEligibleProducts scopes by brandTokens and returns empty for an empty set`() {
        val brandA = brandBuilderProvider.get().build()
        val brandB = brandBuilderProvider.get().build()
        val brandAProduct = Token.generate<PRODUCT>()
        val brandBProduct = Token.generate<PRODUCT>()

        createRow(
            productToken = brandAProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandA.token,
        )
        createRow(
            productToken = brandBProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = brandB.token,
        )

        assertThat(eligibleProductsWithBrands(brandTokens = null)).containsExactlyInAnyOrder(
            DownrankEligibleProduct(productToken = brandAProduct, brandToken = brandA.token),
            DownrankEligibleProduct(productToken = brandBProduct, brandToken = brandB.token),
        )
        assertThat(eligibleProductsWithBrands(brandTokens = setOf(brandA.token))).containsExactly(
            DownrankEligibleProduct(productToken = brandAProduct, brandToken = brandA.token),
        )
        assertThat(eligibleProductsWithBrands(brandTokens = setOf())).isEmpty()
    }

    @Test
    fun `findDownrankEligibleProducts honors pinned now and exact deadline boundary`() {
        clock.setNow(NOW.plusDays(30))
        val atDeadlineProduct = Token.generate<PRODUCT>()
        val justBeforeDeadlineProduct = Token.generate<PRODUCT>()

        createRow(atDeadlineProduct, ProductUniverseProductOptionPriceStatus.PENDING, NOW.minusDays(DEADLINE_DAYS))
        createRow(
            productToken = justBeforeDeadlineProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = NOW.minusDays(DEADLINE_DAYS).plusSeconds(1),
        )

        assertThat(eligibleProductsWithBrands(now = NOW.minusSeconds(1))).isEmpty()
        assertThat(eligibleProductsWithBrands(now = NOW)).containsExactly(
            DownrankEligibleProduct(productToken = atDeadlineProduct, brandToken = brand.token),
        )
        assertThat(eligibleProductsWithBrands(now = NOW.plusSeconds(1))).containsExactlyInAnyOrder(
            DownrankEligibleProduct(productToken = atDeadlineProduct, brandToken = brand.token),
            DownrankEligibleProduct(productToken = justBeforeDeadlineProduct, brandToken = brand.token),
        )
    }

    @Test
    fun `findDownrankEligibleProducts honors stored deadline extensions, boundaries, programs, and toggle`() {
        val amazonExtendedBrand = brandBuilderProvider.get().build()
        val wspBrand = brandBuilderProvider.get().build()

        val olderWaveProduct = Token.generate<PRODUCT>()
        val msrpExtendedProduct = Token.generate<PRODUCT>()
        val amazonExtendedProduct = Token.generate<PRODUCT>()
        val wspProduct = Token.generate<PRODUCT>()

        createRow(
            productToken = olderWaveProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT.minusDays(60),
        )
        createRow(
            productToken = msrpExtendedProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
        )
        createOpenCycle(windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT, actionDeadlineAt = STORED_DEADLINE)

        createRow(
            productToken = amazonExtendedProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = amazonExtendedBrand.token,
        )
        createOpenCycle(
            windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            actionDeadlineAt = STORED_DEADLINE,
            program = AMAZON_ENFORCEMENT,
            brandToken = amazonExtendedBrand.token,
        )

        createRow(
            productToken = wspProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = wspBrand.token,
        )
        createOpenCycle(
            windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            actionDeadlineAt = STORED_DEADLINE,
            program = WSP_ENFORCEMENT,
            brandToken = wspBrand.token,
        )

        val expectedBeforeExtension = listOf(
            DownrankEligibleProduct(productToken = olderWaveProduct, brandToken = brand.token),
            DownrankEligibleProduct(productToken = wspProduct, brandToken = wspBrand.token),
        )
        val expectedAll = expectedBeforeExtension + listOf(
            DownrankEligibleProduct(productToken = msrpExtendedProduct, brandToken = brand.token),
            DownrankEligibleProduct(productToken = amazonExtendedProduct, brandToken = amazonExtendedBrand.token),
        )

        assertThat(eligibleProductsWithBrands(now = NOW)).containsExactlyInAnyOrderElementsOf(expectedBeforeExtension)
        assertThat(eligibleProductsWithBrands(now = STORED_DEADLINE.minusSeconds(1)))
            .containsExactlyInAnyOrderElementsOf(expectedBeforeExtension)
        assertThat(eligibleProductsWithBrands(now = STORED_DEADLINE)).containsExactlyInAnyOrderElementsOf(expectedAll)

        settingsMutator.writeSingleValue(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013, false)

        assertThat(eligibleProductsWithBrands(now = NOW)).containsExactlyInAnyOrderElementsOf(expectedAll)
    }

    @Test
    fun `findDownrankEligibleProducts honors appeal shield boundaries, decided appeals, and extended deadlines`() {
        val atDeadlineAppealBrand = brandBuilderProvider.get().build()
        val afterDeadlineAppealBrand = brandBuilderProvider.get().build()
        val decidedAppealBrand = brandBuilderProvider.get().build()
        val extendedAppealBrand = brandBuilderProvider.get().build()

        val ownDeadline = PAST_DEADLINE_READY_FOR_ACTIONS_AT.plusDays(DEADLINE_DAYS)

        createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = atDeadlineAppealBrand.token,
        )
        val atDeadlinePrice = createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = atDeadlineAppealBrand.token,
        )
        linkAppeal(
            priceToken = atDeadlinePrice,
            appealCreatedAt = ownDeadline,
            brandToken = atDeadlineAppealBrand.token,
            userToken = atDeadlineAppealBrand.ownerUserToken!!,
        )

        val afterDeadlineProduct = Token.generate<PRODUCT>()
        val afterDeadlinePrice = createRow(
            productToken = afterDeadlineProduct,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = afterDeadlineAppealBrand.token,
        )
        linkAppeal(
            priceToken = afterDeadlinePrice,
            appealCreatedAt = ownDeadline.plusSeconds(1),
            brandToken = afterDeadlineAppealBrand.token,
            userToken = afterDeadlineAppealBrand.ownerUserToken!!,
        )

        val decidedAppealProduct = Token.generate<PRODUCT>()
        val decidedAppealPrice = createRow(
            productToken = decidedAppealProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = decidedAppealBrand.token,
        )
        linkAppeal(
            priceToken = decidedAppealPrice,
            appealCreatedAt = BEFORE_DEADLINE,
            brandToken = decidedAppealBrand.token,
            userToken = decidedAppealBrand.ownerUserToken!!,
            decision = CatalogMsrpAppealDecision.REJECTED,
        )

        val extendedAppealPrice = createRow(
            productToken = Token.generate(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            readyForActionsAt = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            brandToken = extendedAppealBrand.token,
        )
        createOpenCycle(
            windowStart = PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            actionDeadlineAt = STORED_DEADLINE,
            brandToken = extendedAppealBrand.token,
        )
        linkAppeal(
            priceToken = extendedAppealPrice,
            appealCreatedAt = AFTER_DEADLINE,
            brandToken = extendedAppealBrand.token,
            userToken = extendedAppealBrand.ownerUserToken!!,
        )

        assertThat(eligibleProductsWithBrands(now = STORED_DEADLINE.plusDays(1))).containsExactlyInAnyOrder(
            DownrankEligibleProduct(productToken = afterDeadlineProduct, brandToken = afterDeadlineAppealBrand.token),
            DownrankEligibleProduct(productToken = decidedAppealProduct, brandToken = decidedAppealBrand.token),
        )
    }

    @Test
    fun `findDownrankEligibleProducts returns empty when no eligible rows exist`() {
        assertThat(eligibleProductsWithBrands()).isEmpty()
    }

    private fun eligibleProductsWithBrands(
        now: DateTime = NOW,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<DownrankEligibleProduct> {
        return transactor.callPrimaryReadOnly { session ->
            fetcher.findDownrankEligibleProducts(
                session = session,
                now = now,
                brandTokens = brandTokens,
            )
        }
    }

    private fun eligibleProducts(brandToken: Token<BRAND>, now: DateTime = NOW): Set<Token<PRODUCT>> =
        transactor.callPrimaryReadOnly { session ->
            fetcher.findDownrankEligibleProductTokensByBrand(
                session = session,
                brandToken = brandToken,
                now = now,
            )
        }

    private fun eligibleBrands(): Set<Token<BRAND>> =
        transactor.callPrimaryReadOnly { session ->
            fetcher.findBrandTokensWithDownrankEligibleProducts(
                session = session,
                now = NOW,
            )
        }

    private fun createRow(
        productToken: Token<PRODUCT>,
        status: ProductUniverseProductOptionPriceStatus,
        readyForActionsAt: DateTime?,
        isEgregious: Boolean = true,
        brandToken: Token<BRAND> = brand.token,
    ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> =
        priceHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = readyForActionsAt ?: PAST_DEADLINE_READY_FOR_ACTIONS_AT,
            status = status,
            productToken = productToken,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
        ).single()

    private fun createOpenCycle(
        windowStart: DateTime,
        actionDeadlineAt: DateTime,
        program: PricingProgram = MSRP_ENFORCEMENT,
        brandToken: Token<BRAND> = brand.token,
    ) {
        transactor.callPrimary { session ->
            cycleFactory.create(
                session = session,
                brandToken = brandToken,
                program = program,
                windowStart = windowStart,
                computedAt = windowStart,
                actionDeadlineAt = actionDeadlineAt,
            )
        }
    }

    private fun linkAppeal(
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        appealCreatedAt: DateTime,
        brandToken: Token<BRAND> = brand.token,
        userToken: Token<USER> = brand.ownerUserToken!!,
        decision: CatalogMsrpAppealDecision? = null,
    ) {
        val feedbackToken = transactor.callPrimary { session ->
            val feedback = feedbackFactory.create(
                session = session,
                brandToken = brandToken,
                userToken = userToken,
                reasons = listOf(CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE),
            )
            feedbackIssueFactory.create(
                session = session,
                mispricingResolutionFeedbackToken = feedback.token,
                productUniverseProductOptionPriceToken = priceToken,
            )
            feedback.token
        }

        clock.setNow(appealCreatedAt)
        transactor.callPrimary { session ->
            val appeal = appealFactory.create(
                session = session,
                brandToken = brandToken,
                mispricingResolutionFeedbackToken = feedbackToken,
            )
            if (decision != null) {
                appeal.setDecision(
                    session = session,
                    decision = decision,
                    decidedByUserToken = userToken,
                    adminComment = null,
                    decidedAt = appealCreatedAt,
                )
            }
        }
    }
}
