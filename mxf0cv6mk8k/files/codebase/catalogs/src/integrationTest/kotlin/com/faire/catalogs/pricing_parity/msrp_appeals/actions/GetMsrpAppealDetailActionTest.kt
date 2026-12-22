package com.faire.catalogs.pricing_parity.msrp_appeals.actions
import com.faire.api.isNotFound
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.PrimaryOnlyTransactor
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsTestFixtures
import com.faire.catalogs.pricing_parity.msrp_appeals.endpoint.GetMsrpAppealDetailAction
import com.faire.catalogs.pricing_parity.msrp_appeals.endpoint.ListBrandMsrpAppealsAction
import com.faire.catalogs.pricing_parity.msrp_appeals.service.GetMsrpAppealDetailService
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.faire.proto.pricing_parity.msrp_review.AppealDecision
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetMsrpAppealDetailActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var msrpAppealsTestFixtures: MsrpAppealsTestFixtures

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        admin = adminUserTesterFactory.create()
    }

    @Test
    fun `returns only selected-for-review issues and maps fields correctly`() {
        val brand = brandBuilderProvider.get().build()
        val brandToken = brand.token
        val faireMsrpPrice = FaireMoney(amountCents = 4_999L, currency = "USD")
        val product = productBuilderProvider.get()
            .setProductAndOptionPrice(wholesalePriceUsdCents = 10_00L, retailPriceUsdCents = 49_99L)
            .build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val referenceMsrp = FaireMoney(amountCents = 3_999L, currency = "USD")
        val productUrl = "https://example.com/my-product"
        val sourceUrl = ProductUniverseProductOptionPriceTestHelper.FAKE_SOURCE_URL

        val (selectedPriceToken, skippedPriceToken) = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brandToken,
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
            productToken = productToken,
            productOptionTokens = listOf(productOptionToken, Token.generate()),
            referenceMsrp = referenceMsrp,
            sourceUrl = sourceUrl,
        )

        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = listOf(selectedPriceToken, skippedPriceToken),
            reasons = listOf(CatalogMispricingResolutionReason.PRODUCTS_DONT_MATCH_WEBSITE),
            selectedForReviewPriceTokens = listOf(selectedPriceToken),
            textReason = "Our prices are correct per our website.",
            productUrlByPriceToken = mapOf(selectedPriceToken to productUrl),
        )

        val response = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = null, pageSize = null)

        assertThat(response.msrpAppealProductOptions).hasSize(1)
        val option = response.msrpAppealProductOptions.single()
        assertThat(option.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(option.productToken).isEqualTo(productToken.id)
        assertThat(option.faireMsrpPrice).isEqualTo(faireMsrpPrice)
        assertThat(option.isResolved).isFalse()
        assertThat(option.brandProvidedUrl).isEqualTo(productUrl)
        assertThat(option.productName).isNotNull()
        assertThat(option.productOptionName).isNotNull()
        assertThat(option.brandSourcePrice).isEqualTo(referenceMsrp)
        assertThat(option.sourceUrl).isEqualTo(sourceUrl)
        assertThat(response.reasons).containsExactly(MispricingFeedbackReason.PRODUCTS_DONT_MATCH_WEBSITE)
        assertThat(response.brandNote).isEqualTo("Our prices are correct per our website.")
        assertThat(response.adminNote).isNull()
        assertThat(response.decision).isNull()
        assertThat(response.approvalThresholdBps).isEqualTo(7_000)
    }

    @Test
    fun `paginates correctly and respects page and pageSize`() {
        val brandToken = brandBuilderProvider.get().build().token
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 3,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            selectedForReviewPriceTokens = priceTokens,
        )

        val page1 = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 1, pageSize = 2)

        assertThat(page1.paginationData?.totalResults).isEqualTo(3L)
        assertThat(page1.paginationData?.pageSize).isEqualTo(2L)
        assertThat(page1.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(page1.paginationData?.pageCount).isEqualTo(2L)
        assertThat(page1.msrpAppealProductOptions).hasSize(2)

        val page2 = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 2, pageSize = 2)

        assertThat(page2.msrpAppealProductOptions).hasSize(1)
    }

    @Test
    fun `source is stable across detail pages and matches the brand list`() {
        val brandToken = brandBuilderProvider.get().build().token
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 3,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            isEgregious = true,
        )
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            selectedForReviewPriceTokens = priceTokens,
        )

        val page1 = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 1, pageSize = 2)
        val page2 = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 2, pageSize = 2)
        val emptyPage = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 3, pageSize = 2)
        val listResponse = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        with(page1) {
            assertThat(msrpAppealProductOptions).hasSize(2)
            assertThat(source).isEqualTo(MispricingIssueSource.AMAZON)
        }
        with(page2) {
            assertThat(msrpAppealProductOptions).hasSize(1)
            assertThat(source).isEqualTo(MispricingIssueSource.AMAZON)
        }
        with(emptyPage) {
            assertThat(msrpAppealProductOptions).isEmpty()
            assertThat(source).isEqualTo(MispricingIssueSource.AMAZON)
        }
        assertThat(listResponse.msrpReviewAuditAppeals.single().source).isEqualTo(MispricingIssueSource.AMAZON)
    }

    @Test
    fun `source ignores a non-egregious row of a different source`() {
        val brandToken = brandBuilderProvider.get().build().token
        val egregiousPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 2,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
            isEgregious = true,
        )
        val nonEgregiousPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            isEgregious = false,
        )
        val priceTokens = egregiousPriceTokens + nonEgregiousPriceTokens
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            selectedForReviewPriceTokens = priceTokens,
        )

        val detailResponse = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = null, pageSize = null)
        val listResponse = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        with(detailResponse) {
            assertThat(msrpAppealProductOptions).hasSize(3)
            assertThat(source).isEqualTo(MispricingIssueSource.AMAZON)
        }
        assertThat(listResponse.msrpReviewAuditAppeals.single().source).isEqualTo(MispricingIssueSource.AMAZON)
    }

    @Test
    fun `excludes issues whose price status is outside both appeal and post-appeal statuses`() {
        val brandToken = brandBuilderProvider.get().build().token
        val includedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 2,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        ) + msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 3,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        // REVIEW_REQUIRED is not in APPEAL_STATUSES or POST_APPEAL_STATUSES, so it should be excluded.
        val excludedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 2,
            status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
        )
        val allPriceTokens = includedPriceTokens + excludedPriceTokens
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = allPriceTokens,
            selectedForReviewPriceTokens = allPriceTokens,
        )

        val response = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = null, pageSize = null)

        assertThat(response.paginationData?.totalResults).isEqualTo(5L)
        assertThat(response.msrpAppealProductOptions).hasSize(5)
    }

    @Test
    fun `includes POST_APPEAL_STATUSES prices (PENDING, REJECTED, RESOLVED) in the detail view`() {
        val brandToken = brandBuilderProvider.get().build().token
        val appealedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 2,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        val pendingPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )
        val rejectedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        )
        val resolvedPriceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )
        val allPriceTokens = appealedPriceTokens + pendingPriceTokens + rejectedPriceTokens + resolvedPriceTokens
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = allPriceTokens,
            selectedForReviewPriceTokens = allPriceTokens,
        )

        val response = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = null, pageSize = null)

        assertThat(response.paginationData?.totalResults).isEqualTo(5L)
        assertThat(response.msrpAppealProductOptions).hasSize(5)
    }

    @Test
    fun `defaults to page 1 and page size 25 when params are null`() {
        val brandToken = brandBuilderProvider.get().build().token
        val appealToken = msrpAppealsTestFixtures.seedAppeal(brandToken)

        val response = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = null, pageSize = null)

        assertThat(response.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(response.paginationData?.pageSize).isEqualTo(25L)
    }

    @Test
    fun `returns approvalThresholdBps reflecting the current threshold setting`() {
        settingsMutator.writeSingleValue(setting = MSRP_APPEAL_APPROVAL_RESOLVED_THRESHOLD_PCT, value = 0.5)
        val brandToken = brandBuilderProvider.get().build().token
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            selectedForReviewPriceTokens = priceTokens,
        )

        val populatedPage = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 1, pageSize = 25)
        val emptyPage = admin.action<GetMsrpAppealDetailAction>()
            .getMsrpAppealDetail(appealToken = appealToken, page = 2, pageSize = 25)

        with(populatedPage) {
            assertThat(msrpAppealProductOptions).hasSize(1)
            assertThat(approvalThresholdBps).isEqualTo(5_000)
        }
        with(emptyPage) {
            assertThat(msrpAppealProductOptions).isEmpty()
            assertThat(approvalThresholdBps).isEqualTo(5_000)
        }
    }

    @Test
    fun `reads appeal details from the primary after an appeal decision`() {
        val brandToken = brandBuilderProvider.get().build().token
        val priceTokens = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        )
        val appealToken = msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = priceTokens,
            selectedForReviewPriceTokens = priceTokens,
        )
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.APPROVED)
        val primaryOnlyTransactor = PrimaryOnlyTransactor(transactor)
        val service = GetMsrpAppealDetailService(
            transactor = primaryOnlyTransactor,
            settings = settings,
        )

        val response = service.getMsrpAppealDetail(appealToken = appealToken, pageNumber = 1, pageSize = 25)

        assertThat(primaryOnlyTransactor.primaryReadCount).isEqualTo(1)
        assertThat(response.decision).isEqualTo(AppealDecision.APPROVED)
    }

    @Test
    fun `returns 404 for unknown appeal token`() {
        assertThatThrownBy {
            admin.action<GetMsrpAppealDetailAction>()
                .getMsrpAppealDetail(
                    appealToken = Token.generate<MSRP_REVIEW_AUDIT_APPEAL>(),
                    page = null,
                    pageSize = null,
                )
        }.isNotFound()
    }
}
