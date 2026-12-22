package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandNameAndShopCurrency
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpQaReviewClaimResponseFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.product.pricing.MispricingIssueSource
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpQaReviewClaimResponseFetcherTest {
    private val session = mockk<ReadSession>()
    private val writeSession = mockk<WriteSession>()
    private val wireAdapter = mockk<WireAdapter>()
    private val fetcher = MsrpQaReviewClaimResponseFetcher(wireAdapter)

    @BeforeEach
    fun setUp() {
        mockkObject(BrandQueries)
        mockkObject(UserQueries)
        mockkObject(ProductQueries)
        mockkObject(ProductOptionPriceQueries)
        mockkObject(ProductUniverseProductOptionPriceQueries)
        mockkObject(MsrpReviewItemQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(BrandQueries)
        unmockkObject(UserQueries)
        unmockkObject(ProductQueries)
        unmockkObject(ProductOptionPriceQueries)
        unmockkObject(ProductUniverseProductOptionPriceQueries)
        unmockkObject(MsrpReviewItemQueries)
    }

    @Test
    fun `populates source when every price in the QA batch has the same capture source`() {
        val batch = stubClaimedBatch()
        MsrpReviewTestFixtures.stubProductUniversePrices(
            session,
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbFirstOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.AMAZON,
            ),
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbSecondOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.AMAZON,
            ),
        )

        val response = fetcher.fetchClaimResponse(
            session = session,
            dbItems = listOf(batch.dbFirstItem, batch.dbSecondItem),
            reviewerToken = batch.reviewerToken,
            startOfTodayForReviewer = DateTime.parse("2026-05-26T00:00:00Z"),
            batchSize = 5,
        )

        assertThat(response.source).isEqualTo(MispricingIssueSource.AMAZON)
        assertThat(response.msrpReviewItems.map { it.productOptions.single().source }.distinct())
            .containsExactly(MispricingIssueSource.AMAZON)
    }

    @Test
    fun `leaves source unset when the QA batch mixes capture sources`() {
        val batch = stubClaimedBatch()
        MsrpReviewTestFixtures.stubProductUniversePrices(
            session,
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbFirstOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
            ),
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbSecondOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            ),
        )

        val response = fetcher.fetchClaimResponse(
            session = session,
            dbItems = listOf(batch.dbFirstItem, batch.dbSecondItem),
            reviewerToken = batch.reviewerToken,
            startOfTodayForReviewer = DateTime.parse("2026-05-26T00:00:00Z"),
            batchSize = 5,
        )

        assertThat(response.source).isNull()
        val itemsByToken = response.msrpReviewItems.associateBy { it.token }
        assertThat(itemsByToken.getValue(batch.dbFirstItem.token.id).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.BRAND_WEBSITE)
        assertThat(itemsByToken.getValue(batch.dbSecondItem.token.id).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.SHOPIFY_INTEGRATION)
    }

    private data class ClaimedBatch(
        val reviewerToken: Token<USER>,
        val dbFirstItem: DbMsrpReviewItem,
        val dbSecondItem: DbMsrpReviewItem,
        val dbFirstOption: DbMsrpReviewItemProductOption,
        val dbSecondOption: DbMsrpReviewItemProductOption,
    )

    private fun stubClaimedBatch(): ClaimedBatch {
        val brandToken = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val reviewerToken = Token.generate<USER>()
        val dbAudit = mockk<DbMsrpReviewAudit> {
            every { this@mockk.brandToken } returns brandToken
        }
        val dbFirstItem = MsrpReviewTestFixtures.buildDbReviewItem(writeSession, wireAdapter, auditToken, dbAudit)
        val dbSecondItem = MsrpReviewTestFixtures.buildDbReviewItem(writeSession, wireAdapter, auditToken, dbAudit)
        val firstSummary = ProductQueries.ProductNameAndUnitMultiplier(
            productToken = Token.generate(),
            productName = "Crew Sock",
            unitMultiplier = 6L,
        )
        val secondSummary = ProductQueries.ProductNameAndUnitMultiplier(
            productToken = Token.generate(),
            productName = "Stoneware Mug",
            unitMultiplier = 12L,
        )
        val dbFirstOption = MsrpReviewTestFixtures.buildDbReviewItemOption(
            writeSession,
            wireAdapter,
            firstSummary.productToken,
        )
        val dbSecondOption = MsrpReviewTestFixtures.buildDbReviewItemOption(
            writeSession,
            wireAdapter,
            secondSummary.productToken,
        )

        every { BrandQueries.getNameAndShopCurrencyByToken(session, brandToken) } returns BrandNameAndShopCurrency(
            name = "Acme Apparel",
            shopCurrency = CurrencyUnit.USD,
        )
        every { MsrpReviewItemQueries.countAssignedItemsForQaReviewInAudit(session, auditToken) } returns 0L
        every { MsrpReviewItemQueries.countQaRequiredItemsForAudit(session, auditToken) } returns 0L
        every {
            MsrpReviewItemQueries.countQaReviewsCompletedSince(
                session = session,
                reviewerToken = reviewerToken,
                reviewedAfter = any(),
            )
        } returns 0L
        every { UserQueries.findFullNamesByTokens(session, any()) } returns mapOf()
        every {
            MsrpReviewItemQueries.fetchProductOptionsByTokens(session, any())
        } returns mapOf(
            dbFirstItem.token to listOf(dbFirstOption),
            dbSecondItem.token to listOf(dbSecondOption),
        )
        every {
            ProductQueries.findNameAndUnitMultiplierByTokens(session, any())
        } returns mapOf(
            firstSummary.productToken to firstSummary,
            secondSummary.productToken to secondSummary,
        )
        val productOptionTokens = setOf(dbFirstOption, dbSecondOption).mapToSet { it.productOptionToken }
        every {
            ProductOptionPriceQueries.findRetailPricesByProductOptionTokens(
                session = session,
                productOptionTokens = productOptionTokens,
                currency = CurrencyUnit.USD,
            )
        } returns mapOf()

        return ClaimedBatch(
            reviewerToken = reviewerToken,
            dbFirstItem = dbFirstItem,
            dbSecondItem = dbSecondItem,
            dbFirstOption = dbFirstOption,
            dbSecondOption = dbSecondOption,
        )
    }
}
