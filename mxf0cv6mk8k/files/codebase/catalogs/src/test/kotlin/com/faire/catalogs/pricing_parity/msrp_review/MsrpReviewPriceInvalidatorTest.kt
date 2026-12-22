package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceInvalidator
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceInvalidatorTest {
    private val clock = mockk<Clock>()
    private val session = mockk<WriteSession>()
    private val invalidator = MsrpReviewPriceInvalidator(clock)

    private val invalidatedReviewStatusByToken =
        mutableMapOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>, ProductUniverseProductOptionPriceReviewStatus>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @Test
    fun `markPricesInvalid short-circuits with empty input and runs no query`() {
        // No query stub is registered. If the function attempted any query call, mockkObject
        // would raise MockKException — so a successful no-op call here proves no query ran.
        invalidator.markPricesInvalid(
            session = session,
            priceTokens = setOf(),
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_NEWER_PRICE_AVAILABLE,
        )

        assertThat(invalidatedReviewStatusByToken).isEmpty()
    }

    @Test
    fun `markPricesInvalid transitions every still-REVIEW_REQUIRED row to INVALID with the given reviewStatus`() {
        val priceTokenA = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val priceTokenB = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val dbRowA = mockReviewRequiredRow(writeSession = session, priceToken = priceTokenA)
        val dbRowB = mockReviewRequiredRow(writeSession = session, priceToken = priceTokenB)
        stubFindReviewRequiredPricesByTokens(
            writeSession = session,
            priceTokens = setOf(priceTokenA, priceTokenB),
            dbRows = listOf(dbRowA, dbRowB),
        )

        invalidator.markPricesInvalid(
            session = session,
            priceTokens = setOf(priceTokenA, priceTokenB),
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
        )

        assertThat(invalidatedReviewStatusByToken).isEqualTo(
            mapOf(
                priceTokenA to ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
                priceTokenB to ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
            ),
        )
    }

    @Test
    fun `markPricesInvalid only transitions rows the requery still returns`() {
        val survivingPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val transitionedOutPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val dbSurvivor = mockReviewRequiredRow(writeSession = session, priceToken = survivingPriceToken)
        stubFindReviewRequiredPricesByTokens(
            writeSession = session,
            priceTokens = setOf(survivingPriceToken, transitionedOutPriceToken),
            dbRows = listOf(dbSurvivor),
        )

        invalidator.markPricesInvalid(
            session = session,
            priceTokens = setOf(survivingPriceToken, transitionedOutPriceToken),
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF,
        )

        assertThat(invalidatedReviewStatusByToken.keys).containsExactly(survivingPriceToken)
        assertThat(invalidatedReviewStatusByToken[survivingPriceToken])
            .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF)
    }

    @Test
    fun `markPricesInvalid leaves no rows transitioned when the requery returns nothing`() {
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        stubFindReviewRequiredPricesByTokens(
            writeSession = session,
            priceTokens = setOf(priceToken),
            dbRows = listOf(),
        )

        invalidator.markPricesInvalid(
            session = session,
            priceTokens = setOf(priceToken),
            reviewStatus = ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS,
        )

        assertThat(invalidatedReviewStatusByToken).isEmpty()
    }

    /**
     * Builds a stub [DbCatalogProductUniverseProductOptionPrice] that transitions to `INVALID` and
     * records the `reviewStatus` it was stamped with (via `setReviewStatus`) into
     * [invalidatedReviewStatusByToken], keyed by `token`, for end-of-test assertions.
     *
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    private fun mockReviewRequiredRow(
        writeSession: WriteSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbCatalogProductUniverseProductOptionPrice {
        writeSession.hashCode()
        val dbRow = mockk<DbCatalogProductUniverseProductOptionPrice>()
        every { dbRow.token } returns priceToken
        every {
            dbRow.transitionStatus(session = session, newStatus = ProductUniverseProductOptionPriceStatus.INVALID, clock = clock)
        } returns Unit
        every {
            dbRow.setReviewStatus(session = session, reviewStatus = any())
        } answers {
            invalidatedReviewStatusByToken[priceToken] = secondArg<ProductUniverseProductOptionPriceReviewStatus>()
        }
        return dbRow
    }

    /**
     * Stubs [ProductUniverseProductOptionPriceQueries.findReviewRequiredPricesByTokens] for the
     * given [priceTokens] argument. [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers taking a DbEntity parameter.
     */
    private fun stubFindReviewRequiredPricesByTokens(
        writeSession: WriteSession,
        priceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
        dbRows: List<DbCatalogProductUniverseProductOptionPrice>,
    ) {
        writeSession.hashCode()
        every {
            ProductUniverseProductOptionPriceQueries.findReviewRequiredPricesByTokens(
                session = session,
                priceTokens = priceTokens,
            )
        } returns dbRows
    }
}
