package com.faire.catalogs.pricing_parity.msrp_appeals

import com.faire.catalogs.persistence.pricing_parity.feedback.entities.DbCatalogMispricingResolutionFeedbackIssue
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.MispricingResolutionFeedbackIssueId
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.DbCatalogMsrpViolationAppeal
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.msrp_appeals.service.MsrpAppealDetailResponseBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock.Companion.FAIRE_EPOCH
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.product.pricing.MispricingIssueSource
import com.faire.proto.pricing_parity.msrp_review.MsrpAppealDetailsResponse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAppealDetailResponseBuilderTest {

    private val session = mockk<ReadSession>()

    @Test
    fun `isResolved is true when price status is RESOLVED`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()

        val price = fakePrice(session, priceToken, optionToken, productToken, ProductUniverseProductOptionPriceStatus.RESOLVED)
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().isResolved).isTrue()
    }

    @Test
    fun `isResolved is true when price status is REJECTED`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()

        val price = fakePrice(session, priceToken, optionToken, productToken, ProductUniverseProductOptionPriceStatus.REJECTED)
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().isResolved).isTrue()
    }

    @Test
    fun `brandToken is populated from the appeal entity`() {
        val expectedBrandToken = Token.generate<BRAND>()
        val dbAppeal = mockk<DbCatalogMsrpViolationAppeal> {
            every { token } returns Token.generate<MSRP_REVIEW_AUDIT_APPEAL>()
            every { this@mockk.brandToken } returns expectedBrandToken
            every { adminNote } returns null
            every { decision } returns null
            every { createdAt } returns FAIRE_EPOCH
        }

        val response = MsrpAppealDetailResponseBuilder.buildResponse(
            session = session,
            dbAppeal = dbAppeal,
            dbIssuePage = QueryResultWithTotalCount(totalCount = 0L, results = listOf()),
            pageNumber = 1,
            pageSize = 25,
        )

        with(response) {
            assertThat(brandToken).isEqualTo(expectedBrandToken.id)
            assertThat(source).isNull()
        }
    }

    @Test
    fun `sourceUrl is populated from the backing price`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()
        val sourceUrl = "https://brand.example.com/products/widget"

        val price = fakePrice(
            session,
            priceToken,
            optionToken,
            productToken,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            sourceUrl = sourceUrl,
        )
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().sourceUrl).isEqualTo(sourceUrl)
    }

    @Test
    fun `sourceProductOptionName is populated from the backing price`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()
        val sourceProductOptionName = "Widget Large"

        val price = fakePrice(
            session,
            priceToken,
            optionToken,
            productToken,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            sourceProductOptionName = sourceProductOptionName,
        )
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().sourceProductOptionName)
            .isEqualTo(sourceProductOptionName)
    }

    @Test
    fun `sourceProductOptionName is null when the backing price has none`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()

        val price = fakePrice(session, priceToken, optionToken, productToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().sourceProductOptionName).isNull()
    }

    @Test
    fun `populates source when all linked prices share a single source`() {
        val sources = listOf(
            MispricingIssueSource.BRAND_WEBSITE,
            MispricingIssueSource.SHOPIFY_INTEGRATION,
            MispricingIssueSource.AMAZON,
        )
        for (source in sources) {
            val response = buildResponse(session, source = source)
            assertThat(response.source).isEqualTo(source)
        }
    }

    @Test
    fun `leaves source unset when linked prices have mixed sources`() {
        val response = buildResponse(session, source = null)
        assertThat(response.source).isNull()
    }

    @Test
    fun `populates source when sourceUrl and sourceProductOptionName are both null`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()

        val price = fakePrice(
            session,
            priceToken,
            optionToken,
            productToken,
            ProductUniverseProductOptionPriceStatus.APPEALED,
            sourceUrl = null,
            sourceProductOptionName = null,
        )
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
            source = MispricingIssueSource.AMAZON,
        )

        assertThat(response.source).isEqualTo(MispricingIssueSource.AMAZON)
        with(response.msrpAppealProductOptions.single()) {
            assertThat(sourceUrl).isNull()
            assertThat(sourceProductOptionName).isNull()
        }
    }

    @Test
    fun `isResolved is false when price status is APPEALED`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val productToken = Token.generate<PRODUCT>()

        val price = fakePrice(session, priceToken, optionToken, productToken, ProductUniverseProductOptionPriceStatus.APPEALED)
        val issue = fakeIssue(session, priceToken)

        val response = buildResponse(
            session,
            dbIssuePage = singlePage(session, issue),
            productUniversePricesByToken = mapOf(priceToken to price),
        )

        assertThat(response.msrpAppealProductOptions.single().isResolved).isFalse()
    }

    @ParameterizedTest
    @CsvSource(
        "0.0, 0",
        "0.5, 5000",
        "0.70, 7000",
        "1.0, 10000",
        "0.29, 2900",
        "0.33334, 3333",
        "0.33335, 3334",
    )
    fun `converts approvalThresholdPct to whole basis points`(
        approvalThresholdPct: Double,
        expectedBps: Int,
    ) {
        val response = buildResponse(session, approvalThresholdPct = approvalThresholdPct)

        assertThat(response.approvalThresholdBps).isEqualTo(expectedBps)
    }

    @ParameterizedTest
    @ValueSource(
        doubles = [
            -0.01,
            1.01,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
        ],
    )
    fun `leaves approvalThresholdBps null when threshold is outside 0 to 1`(
        approvalThresholdPct: Double,
    ) {
        val response = buildResponse(session, approvalThresholdPct = approvalThresholdPct)

        assertThat(response.approvalThresholdBps).isNull()
    }

    @Test
    fun `leaves approvalThresholdBps null when threshold is not provided`() {
        val response = buildResponse(session, approvalThresholdPct = null)

        assertThat(response.approvalThresholdBps).isNull()
    }

    private fun fakePrice(
        session: ReadSession,
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        optionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        status: ProductUniverseProductOptionPriceStatus,
        sourceUrl: String? = null,
        sourceProductOptionName: String? = null,
    ): DbCatalogProductUniverseProductOptionPrice {
        session.hashCode()
        return mockk {
            every { this@mockk.token } returns token
            every { this@mockk.productOptionToken } returns optionToken
            every { this@mockk.productToken } returns productToken
            every { this@mockk.status } returns status
            every { referenceMsrp } returns FaireMoney(amountCents = 1_000L, currency = "USD")
            every { this@mockk.sourceUrl } returns sourceUrl
            every { this@mockk.sourceProductOptionName } returns sourceProductOptionName
        }
    }

    private fun fakeIssue(
        session: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbCatalogMispricingResolutionFeedbackIssue {
        session.hashCode()
        return mockk {
            every { cid } returns MispricingResolutionFeedbackIssueId(
                mispricingResolutionFeedbackToken = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>(),
                productUniverseProductOptionPriceToken = priceToken,
            )
            every { productUniverseProductOptionPriceToken } returns priceToken
            every { productUrl } returns null
        }
    }

    private fun singlePage(
        session: ReadSession,
        issue: DbCatalogMispricingResolutionFeedbackIssue,
    ): QueryResultWithTotalCount<DbCatalogMispricingResolutionFeedbackIssue> {
        session.hashCode()
        return QueryResultWithTotalCount(totalCount = 1L, results = listOf(issue))
    }

    private fun buildResponse(
        session: ReadSession,
        dbIssuePage: QueryResultWithTotalCount<DbCatalogMispricingResolutionFeedbackIssue> =
            QueryResultWithTotalCount(totalCount = 0L, results = listOf()),
        productUniversePricesByToken: Map<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, DbCatalogProductUniverseProductOptionPrice> =
            mapOf(),
        decision: CatalogMsrpAppealDecision? = null,
        source: MispricingIssueSource? = null,
        approvalThresholdPct: Double? = null,
        pageNumber: Int = 1,
        pageSize: Int = 25,
    ): MsrpAppealDetailsResponse = MsrpAppealDetailResponseBuilder.buildResponse(
        session = session,
        dbAppeal = fakeAppeal(session, decision),
        dbIssuePage = dbIssuePage,
        pageNumber = pageNumber,
        pageSize = pageSize,
        productUniversePricesByToken = productUniversePricesByToken,
        source = source,
        approvalThresholdPct = approvalThresholdPct,
    )

    private fun fakeAppeal(
        session: ReadSession,
        decision: CatalogMsrpAppealDecision?,
    ): DbCatalogMsrpViolationAppeal {
        session.hashCode()
        return mockk {
            every { token } returns Token.generate<MSRP_REVIEW_AUDIT_APPEAL>()
            every { brandToken } returns Token.generate<BRAND>()
            every { adminNote } returns null
            every { this@mockk.decision } returns decision
            every { createdAt } returns FAIRE_EPOCH
        }
    }
}
