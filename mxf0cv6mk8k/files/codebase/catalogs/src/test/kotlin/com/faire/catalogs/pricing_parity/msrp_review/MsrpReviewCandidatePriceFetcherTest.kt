package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidateBatch
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidatePriceFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MAX_PRODUCT_OPTIONS = 500
private const val USD = "USD"
private const val MSRP_AMOUNT_ONE = 1_000L
private const val MSRP_AMOUNT_TWO = 2_000L

private val EARLIEST_CAPTURED_AT = DateTime(1L)
private val MID_CAPTURED_AT = DateTime(2L)
private val LATEST_CAPTURED_AT = DateTime(3L)
private val OPTION_TWO_CAPTURED_AT = DateTime(4L)
private val MSRP_ONE = FaireMoney(amountCents = MSRP_AMOUNT_ONE, currency = USD)
private val MSRP_TWO = FaireMoney(amountCents = MSRP_AMOUNT_TWO, currency = USD)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewCandidatePriceFetcherTest {
    private val session = mockk<ReadSession>()
    private val writeSession = mockk<WriteSession>()
    private val fetcher = MsrpReviewCandidatePriceFetcher()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @Test
    fun `fetchCandidatePrices returns latest row per option and stale tokens`() {
        val brandToken = Token.generate<BRAND>()
        val productOneToken = Token.generate<PRODUCT>()
        val productTwoToken = Token.generate<PRODUCT>()
        val optionOneToken = Token.generate<PRODUCT_OPTION>()
        val optionTwoToken = Token.generate<PRODUCT_OPTION>()

        val optionOneLatest = buildMockPriceRow(
            writeSession = writeSession,
            productOptionToken = optionOneToken,
            productToken = productOneToken,
            brandToken = brandToken,
            referenceMsrp = MSRP_TWO,
            capturedAt = LATEST_CAPTURED_AT,
        )
        val optionOneStaleOldest = buildMockPriceRow(
            writeSession = writeSession,
            productOptionToken = optionOneToken,
            productToken = productOneToken,
            brandToken = brandToken,
            referenceMsrp = MSRP_ONE,
            capturedAt = EARLIEST_CAPTURED_AT,
        )
        val optionOneStaleNewer = buildMockPriceRow(
            writeSession = writeSession,
            productOptionToken = optionOneToken,
            productToken = productOneToken,
            brandToken = brandToken,
            referenceMsrp = MSRP_ONE,
            capturedAt = MID_CAPTURED_AT,
        )
        val optionTwoOnlyRow = buildMockPriceRow(
            writeSession = writeSession,
            productOptionToken = optionTwoToken,
            productToken = productTwoToken,
            brandToken = brandToken,
            referenceMsrp = MSRP_TWO,
            capturedAt = OPTION_TWO_CAPTURED_AT,
        )

        val rowsByOption = mapOf(
            optionOneToken to listOf(optionOneStaleOldest, optionOneLatest, optionOneStaleNewer),
            optionTwoToken to listOf(optionTwoOnlyRow),
        )
        val productOptionTokens = rowsByOption.keys.toList()
        stubProductOptionsRequiringReview(
            readSession = session,
            productOptionTokens = productOptionTokens,
        )
        stubUnqueuedRowsResult(
            readSession = session,
            productOptionTokens = productOptionTokens,
            rowsByOption = rowsByOption,
        )

        val result = fetcher.fetchCandidatePrices(session)

        with(result) {
            assertThat(latestPrices.map { it.priceToken }).containsExactlyInAnyOrder(
                optionOneLatest.token,
                optionTwoOnlyRow.token,
            )
            assertThat(stalePriceTokens).containsExactlyInAnyOrder(
                optionOneStaleOldest.token,
                optionOneStaleNewer.token,
            )
        }
    }

    @Test
    fun `fetchCandidatePrices returns empty batch when no prices are returned`() {
        stubProductOptionsRequiringReview(
            readSession = session,
            productOptionTokens = listOf(),
        )

        val result = fetcher.fetchCandidatePrices(session)

        assertThat(result).isEqualTo(MsrpReviewCandidateBatch.EMPTY)
    }

    private fun buildMockPriceRow(
        writeSession: WriteSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        referenceMsrp: FaireMoney,
        capturedAt: DateTime,
    ): DbCatalogProductUniverseProductOptionPrice {
        writeSession.hashCode()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        return mockk<DbCatalogProductUniverseProductOptionPrice> {
            every { token } returns priceToken
            every { this@mockk.productOptionToken } returns productOptionToken
            every { this@mockk.productToken } returns productToken
            every { this@mockk.brandToken } returns brandToken
            every { this@mockk.referenceMsrp } returns referenceMsrp
            every { this@mockk.capturedAt } returns capturedAt
        }
    }

    private fun stubProductOptionsRequiringReview(
        readSession: ReadSession,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ) {
        every {
            ProductUniverseProductOptionPriceQueries.findProductOptionsWithUnqueuedPricesRequiringReview(
                session = readSession,
                maxProductOptions = MAX_PRODUCT_OPTIONS,
            )
        } returns productOptionTokens
    }

    private fun stubUnqueuedRowsResult(
        readSession: ReadSession,
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
        rowsByOption: Map<Token<PRODUCT_OPTION>, List<DbCatalogProductUniverseProductOptionPrice>>,
    ) {
        every {
            ProductUniverseProductOptionPriceQueries.findUnqueuedPricesRequiringReviewByProductOptions(
                session = readSession,
                productOptionTokens = productOptionTokens,
            )
        } returns rowsByOption
    }
}
