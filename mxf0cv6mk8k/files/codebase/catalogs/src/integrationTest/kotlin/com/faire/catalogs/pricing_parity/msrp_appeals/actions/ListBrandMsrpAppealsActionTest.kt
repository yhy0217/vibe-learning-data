package com.faire.catalogs.pricing_parity.msrp_appeals.actions
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.msrp_appeals.MsrpAppealsTestFixtures
import com.faire.catalogs.pricing_parity.msrp_appeals.endpoint.ListBrandMsrpAppealsAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.product.pricing.SubmitMispricingFeedbackRequest.MispricingFeedbackReason
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListBrandMsrpAppealsActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var msrpAppealsTestFixtures: MsrpAppealsTestFixtures

    private lateinit var admin: AdminUserTester

    @BeforeEach
    fun setUp() {
        admin = adminUserTesterFactory.create()
    }

    @Test
    fun `returns empty list when no appeals exist for brand`() {
        val brandToken = brandBuilderProvider.get().build().token

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        assertThat(response.msrpReviewAuditAppeals).isEmpty()
        assertThat(response.paginationData?.totalResults).isEqualTo(0L)
    }

    @Test
    fun `scopes appeals to the requested brand only`() {
        val targetBrand = brandBuilderProvider.get().build().token
        val otherBrand = brandBuilderProvider.get().build().token

        msrpAppealsTestFixtures.seedAppeal(brandToken = targetBrand)
        msrpAppealsTestFixtures.seedAppeal(brandToken = otherBrand)

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = targetBrand, page = null, pageSize = null)

        assertThat(response.msrpReviewAuditAppeals).hasSize(1)
        assertThat(response.msrpReviewAuditAppeals.single().brandToken).isEqualTo(targetBrand.id)
    }

    @Test
    fun `returns appeals ordered by created_at DESC`() {
        val brandToken = brandBuilderProvider.get().build().token

        clock.advance(0)
        val olderToken = seedDecidedAppeal(brandToken)

        clock.advance(TimeUnit.SECONDS.toMillis(5))
        val newerToken = msrpAppealsTestFixtures.seedAppeal(brandToken = brandToken)

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        val tokenIds = response.msrpReviewAuditAppeals.map { it.token }
        assertThat(tokenIds).containsExactly(newerToken.id, olderToken.id)
    }

    @Test
    fun `populates numProductOptions and numResolvedProductOptions`() {
        val brandToken = brandBuilderProvider.get().build().token

        // Selected for review — counted in numProductOptions (APPEAL_STATUSES)
        val appealedToken = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        ).single()

        // Selected for review — counted in numProductOptions (POST_APPEAL_STATUSES) and numResolvedProductOptions.
        // REJECTED means the appeal decision was applied and the brand's self-rejection was accepted.
        val resolvedSelectedToken = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        ).single()
        val rejectedSelectedToken = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
        ).single()

        // Not selected for review — excluded from both counts
        val notSelectedToken = msrpAppealsTestFixtures.seedPriceRows(
            brandToken = brandToken,
            count = 1,
            status = ProductUniverseProductOptionPriceStatus.APPEALED,
        ).single()

        val selectedForReview = listOf(
            appealedToken,
            resolvedSelectedToken,
            rejectedSelectedToken,
        )
        val allPriceTokens = selectedForReview + listOf(notSelectedToken)

        msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = allPriceTokens,
            selectedForReviewPriceTokens = selectedForReview,
        )

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        val appeal = response.msrpReviewAuditAppeals.single()
        // APPEALED (APPEAL_STATUSES) + RESOLVED + REJECTED (POST_APPEAL_STATUSES)
        assertThat(appeal.numProductOptions).isEqualTo(3L)
        // RESOLVED + REJECTED
        assertThat(appeal.numResolvedProductOptions).isEqualTo(2L)
    }

    @Test
    fun `maps feedback reasons to MispricingFeedbackReasons`() {
        val brandToken = brandBuilderProvider.get().build().token
        val priceToken = msrpAppealsTestFixtures.seedPriceRows(brandToken = brandToken, count = 1).single()

        msrpAppealsTestFixtures.seedAppealWithFeedbackAndIssues(
            brandToken = brandToken,
            priceTokens = listOf(priceToken),
            reasons = listOf(CatalogMispricingResolutionReason.PRODUCTS_DONT_MATCH_WEBSITE),
        )

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        assertThat(response.msrpReviewAuditAppeals.single().reasons)
            .containsExactly(MispricingFeedbackReason.PRODUCTS_DONT_MATCH_WEBSITE)
    }

    @Test
    fun `paginates correctly and populates totalResults and pageCount`() {
        val brandToken = brandBuilderProvider.get().build().token

        repeat(3) {
            clock.advance(TimeUnit.SECONDS.toMillis(1))
            seedDecidedAppeal(brandToken)
        }

        val page1 = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = 1, pageSize = 2)

        assertThat(page1.paginationData?.totalResults).isEqualTo(3L)
        assertThat(page1.paginationData?.pageCount).isEqualTo(2L)
        assertThat(page1.msrpReviewAuditAppeals).hasSize(2)

        val page2 = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = 2, pageSize = 2)

        assertThat(page2.msrpReviewAuditAppeals).hasSize(1)
    }

    @Test
    fun `defaults to page 1 and page size 25 when params are null`() {
        val brandToken = brandBuilderProvider.get().build().token

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = null)

        assertThat(response.paginationData?.pageNumber).isEqualTo(1L)
        assertThat(response.paginationData?.pageSize).isEqualTo(25L)
    }

    @Test
    fun `clamps oversized pageSize to the maximum of 50`() {
        val brandToken = brandBuilderProvider.get().build().token

        val response = admin.action<ListBrandMsrpAppealsAction>()
            .listBrandMsrpAppeals(brandToken = brandToken, page = null, pageSize = 100)

        assertThat(response.paginationData?.pageSize).isEqualTo(50L)
    }

    private fun seedDecidedAppeal(brandToken: Token<BRAND>): Token<MSRP_REVIEW_AUDIT_APPEAL> {
        val appealToken = msrpAppealsTestFixtures.seedAppeal(brandToken = brandToken)
        msrpAppealsTestFixtures.decideAppeal(appealToken, CatalogMsrpAppealDecision.REJECTED)
        return appealToken
    }
}
