package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandNameAndShopCurrency
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.UserQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpInitialReviewClaimResponseFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.ClaimMsrpItemsForInitialReviewResponse
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOptionSellerRelationshipEnum.SellerRelationship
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
internal class MsrpInitialReviewClaimResponseFetcherTest {
    private val session = mockk<ReadSession>()
    private val writeSession = mockk<WriteSession>()
    private val wireAdapter = mockk<WireAdapter>()
    private val fetcher = MsrpInitialReviewClaimResponseFetcher(wireAdapter)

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
    fun `populates faireCaseSize and source details on every option of an item`() {
        val batch = stubTwoItemBatch()
        val firstSourceUrl = "https://example.com/crew-sock"
        val firstSourceProductOptionName = "Source Crew Sock"
        val secondSourceUrl = "https://example.com/mug"
        val secondSourceProductOptionName = "Source Mug"

        MsrpReviewTestFixtures.stubProductUniversePrices(
            session,
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbFirstOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                sourceUrl = firstSourceUrl,
                sourceProductOptionName = firstSourceProductOptionName,
            ),
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbSecondOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                sourceUrl = secondSourceUrl,
                sourceProductOptionName = secondSourceProductOptionName,
            ),
        )

        val response = fetchClaimResponse(batch)

        val itemsByToken = response.msrpReviewItems.associateBy { it.token }
        with(itemsByToken.getValue(batch.dbFirstItem.token.id).productOptions.single()) {
            assertThat(faireCaseSize).isEqualTo(6L)
            assertThat(sellerRelationship).isNull()
            assertThat(sourceUrl).isEqualTo(firstSourceUrl)
            assertThat(sourceProductOptionName).isEqualTo(firstSourceProductOptionName)
            assertThat(source).isEqualTo(MispricingIssueSource.BRAND_WEBSITE)
        }
        with(itemsByToken.getValue(batch.dbSecondItem.token.id).productOptions.single()) {
            assertThat(faireCaseSize).isEqualTo(12L)
            assertThat(sellerRelationship).isNull()
            assertThat(sourceUrl).isEqualTo(secondSourceUrl)
            assertThat(sourceProductOptionName).isEqualTo(secondSourceProductOptionName)
            assertThat(source).isEqualTo(MispricingIssueSource.BRAND_WEBSITE)
        }
        assertThat(response.source).isEqualTo(MispricingIssueSource.BRAND_WEBSITE)
    }

    @Test
    fun `populates sellerRelationship from the backing product universe price`() {
        val brandToken = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val reviewerToken = Token.generate<USER>()
        val dbAudit = buildDbAuditMock(writeSession, brandToken)
        val dbItem = MsrpReviewTestFixtures.buildDbReviewItem(writeSession, wireAdapter, auditToken, dbAudit)
        val productSummary = buildProductSummary("Crew Sock", unitMultiplier = 6L)
        val dbOption = MsrpReviewTestFixtures.buildDbReviewItemOption(
            writeSession,
            wireAdapter,
            productSummary.productToken,
        )

        stubBrand(brandToken)
        stubReviewStatistics(auditToken, reviewerToken)
        every { UserQueries.findFullNamesByTokens(session, any()) } returns mapOf()
        stubFetchProductOptionsByTokens(writeSession, mapOf(dbItem.token to listOf(dbOption)))
        stubFindNameAndUnitMultiplierByTokens(productSummary)
        stubFindRetailPricesByProductOptionTokens(writeSession, dbOption)
        MsrpReviewTestFixtures.stubProductUniversePrices(
            session,
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = dbOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                sellerRelationship = ProductUniverseProductOptionPriceSellerRelationship.THIRD_PARTY_RESELLER,
            ),
        )

        val response = fetcher.fetchClaimResponse(
            session = session,
            dbItems = listOf(dbItem),
            reviewerToken = reviewerToken,
            startOfTodayForReviewer = DateTime.parse("2026-05-26T00:00:00Z"),
            batchSize = 5,
        )

        assertThat(response.msrpReviewItems.single().productOptions.single().sellerRelationship)
            .isEqualTo(SellerRelationship.THIRD_PARTY_RESELLER)
    }

    @Test
    fun `populates source when every price in the batch has the same capture source`() {
        val batch = stubTwoItemBatch()
        MsrpReviewTestFixtures.stubProductUniversePrices(
            session,
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbFirstOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            ),
            MsrpReviewTestFixtures.buildProductUniversePriceMock(
                writeSession,
                token = batch.dbSecondOption.productUniversePriceToken,
                source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            ),
        )

        val response = fetchClaimResponse(batch)

        assertThat(response.source).isEqualTo(MispricingIssueSource.SHOPIFY_INTEGRATION)
    }

    @Test
    fun `leaves source unset when the batch mixes capture sources`() {
        val batch = stubTwoItemBatch()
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
                source = ProductUniverseProductOptionPriceSource.AMAZON,
            ),
        )

        val response = fetchClaimResponse(batch)

        val itemsByToken = response.msrpReviewItems.associateBy { it.token }
        assertThat(response.source).isNull()
        assertThat(itemsByToken.getValue(batch.dbFirstItem.token.id).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.BRAND_WEBSITE)
        assertThat(itemsByToken.getValue(batch.dbSecondItem.token.id).productOptions.single().source)
            .isEqualTo(MispricingIssueSource.AMAZON)
    }

    private data class TwoItemBatch(
        val reviewerToken: Token<USER>,
        val dbFirstItem: DbMsrpReviewItem,
        val dbSecondItem: DbMsrpReviewItem,
        val dbFirstOption: DbMsrpReviewItemProductOption,
        val dbSecondOption: DbMsrpReviewItemProductOption,
    )

    private fun stubTwoItemBatch(): TwoItemBatch {
        val brandToken = Token.generate<BRAND>()
        val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
        val reviewerToken = Token.generate<USER>()
        val dbAudit = buildDbAuditMock(writeSession, brandToken)
        val dbFirstItem = MsrpReviewTestFixtures.buildDbReviewItem(writeSession, wireAdapter, auditToken, dbAudit)
        val dbSecondItem = MsrpReviewTestFixtures.buildDbReviewItem(writeSession, wireAdapter, auditToken, dbAudit)
        val firstSummary = buildProductSummary("Crew Sock", unitMultiplier = 6L)
        val secondSummary = buildProductSummary("Stoneware Mug", unitMultiplier = 12L)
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

        stubBrand(brandToken)
        stubReviewStatistics(auditToken, reviewerToken)
        every { UserQueries.findFullNamesByTokens(session, any()) } returns mapOf()
        stubFetchProductOptionsByTokens(
            writeSession,
            mapOf(
                dbFirstItem.token to listOf(dbFirstOption),
                dbSecondItem.token to listOf(dbSecondOption),
            ),
        )
        stubFindNameAndUnitMultiplierByTokens(firstSummary, secondSummary)
        stubFindRetailPricesByProductOptionTokens(writeSession, dbFirstOption, dbSecondOption)

        return TwoItemBatch(
            reviewerToken = reviewerToken,
            dbFirstItem = dbFirstItem,
            dbSecondItem = dbSecondItem,
            dbFirstOption = dbFirstOption,
            dbSecondOption = dbSecondOption,
        )
    }

    private fun fetchClaimResponse(batch: TwoItemBatch): ClaimMsrpItemsForInitialReviewResponse = fetcher.fetchClaimResponse(
        session = session,
        dbItems = listOf(batch.dbFirstItem, batch.dbSecondItem),
        reviewerToken = batch.reviewerToken,
        startOfTodayForReviewer = DateTime.parse("2026-05-26T00:00:00Z"),
        batchSize = 5,
    )

    /**
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    private fun buildDbAuditMock(
        writeSession: WriteSession,
        brandToken: Token<BRAND>,
    ): DbMsrpReviewAudit {
        writeSession.hashCode()
        return mockk<DbMsrpReviewAudit> {
            every { this@mockk.brandToken } returns brandToken
        }
    }

    private fun buildProductSummary(
        productName: String,
        unitMultiplier: Long,
    ): ProductQueries.ProductNameAndUnitMultiplier = ProductQueries.ProductNameAndUnitMultiplier(
        productToken = Token.generate(),
        productName = productName,
        unitMultiplier = unitMultiplier,
    )

    private fun stubBrand(brandToken: Token<BRAND>) {
        every { BrandQueries.getNameAndShopCurrencyByToken(session, brandToken) } returns BrandNameAndShopCurrency(
            name = "Acme Apparel",
            shopCurrency = CurrencyUnit.USD,
        )
    }

    private fun stubReviewStatistics(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        reviewerToken: Token<USER>,
    ) {
        every { MsrpReviewItemQueries.countAssignedItemsForInitialReviewInAudit(session, auditToken) } returns 0L
        every { MsrpReviewItemQueries.countTotalItemsForAudit(session, auditToken) } returns 0L
        every {
            MsrpReviewItemQueries.countInitialReviewsCompletedSince(
                session = session,
                reviewerToken = reviewerToken,
                reviewedAfter = any(),
            )
        } returns 0L
    }

    /**
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers taking a DbEntity parameter.
     */
    private fun stubFetchProductOptionsByTokens(
        writeSession: WriteSession,
        optionsByItemToken: Map<Token<MSRP_REVIEW_ITEM>, List<DbMsrpReviewItemProductOption>>,
    ) {
        writeSession.hashCode()
        every {
            MsrpReviewItemQueries.fetchProductOptionsByTokens(session, optionsByItemToken.keys)
        } returns optionsByItemToken
    }

    private fun stubFindNameAndUnitMultiplierByTokens(
        vararg summaries: ProductQueries.ProductNameAndUnitMultiplier,
    ) {
        val byToken = summaries.associateBy { it.productToken }
        every {
            ProductQueries.findNameAndUnitMultiplierByTokens(session, byToken.keys)
        } returns byToken
    }

    /**
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers taking a DbEntity parameter.
     */
    private fun stubFindRetailPricesByProductOptionTokens(
        writeSession: WriteSession,
        vararg dbOptions: DbMsrpReviewItemProductOption,
    ) {
        writeSession.hashCode()
        val productOptionTokens = dbOptions.mapToSet { it.productOptionToken }
        every {
            ProductOptionPriceQueries.findRetailPricesByProductOptionTokens(
                session = session,
                productOptionTokens = productOptionTokens,
                currency = CurrencyUnit.USD,
            )
        } returns mapOf()
    }
}
