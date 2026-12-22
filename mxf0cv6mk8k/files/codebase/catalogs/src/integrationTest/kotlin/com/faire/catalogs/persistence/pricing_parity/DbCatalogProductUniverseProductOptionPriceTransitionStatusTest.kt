package com.faire.catalogs.persistence.pricing_parity
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class DbCatalogProductUniverseProductOptionPriceTransitionStatusTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `transitionStatus sets statusChangedAt on a valid transition`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.REJECTED, clock)
        }

        val statusChangedAt: DateTime? = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).statusChangedAt
        }
        assertThat(statusChangedAt).isNotNull()
    }

    @Test
    fun `transitionStatus sets firstResolvedAt when transitioning to RESOLVED for the first time`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.firstResolvedAt).isNotNull()
        assertThat(row.statusChangedAt).isNotNull()
    }

    @Test
    fun `transitionStatus does not set firstResolvedAt when transitioning to a non-RESOLVED status`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.REJECTED, clock)
        }

        val firstResolvedAt: DateTime? = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).firstResolvedAt
        }
        assertThat(firstResolvedAt).isNull()
    }

    @Test
    fun `transitionStatus sets firstResolvedAt when transitioning to RESOLVED from REJECTED`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.REJECTED, clock)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.firstResolvedAt).isNotNull()
        assertThat(row.statusChangedAt).isNotNull()
    }

    @Test
    fun `transitionStatus does not overwrite firstResolvedAt when already set`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }
        val firstResolvedAt = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).firstResolvedAt
        }

        transactor.callPrimary { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.PENDING, clock)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }

        val firstResolvedAtAfterSecondResolution = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).firstResolvedAt
        }
        assertThat(firstResolvedAtAfterSecondResolution).isEqualTo(firstResolvedAt)
    }

    @Test
    fun `transitionStatus allows PENDING to STALE`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.STALE, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.status).isEqualTo(ProductUniverseProductOptionPriceStatus.STALE)
        assertThat(row.statusChangedAt).isNotNull()
    }

    @Test
    fun `transitionStatus allows STALE to RESOLVED for late remediation`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.STALE,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        assertThat(row.firstResolvedAt).isNotNull()
    }

    @Test
    fun `transitionStatus sets reopenedAt when moving from RESOLVED back to PENDING`() {
        val pricingIssueToken = createResolvedPricingIssueToken()
        clock.advance(Duration.ofDays(1))

        reopen(pricingIssueToken)

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        assertThat(row.reopenedAt).isNotNull()
    }

    @Test
    fun `transitionStatus does not set reopenedAt when an appeal bounces the issue back to PENDING`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()

        transactor.callPrimary { session ->
            val dbPrice = ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.APPEALED, clock)
            dbPrice.transitionStatus(session, ProductUniverseProductOptionPriceStatus.PENDING, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        assertThat(row.reopenedAt).isNull()
    }

    @Test
    fun `reopenedAt keeps the most recent time when an issue is reopened twice`() {
        val pricingIssueToken = createResolvedPricingIssueToken()
        reopen(pricingIssueToken)
        val firstReopenedAt = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).reopenedAt
        }

        clock.advance(Duration.ofDays(1))
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }
        clock.advance(Duration.ofDays(1))
        reopen(pricingIssueToken)

        val secondReopenedAt = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).reopenedAt
        }
        assertThat(secondReopenedAt!!.millis).isGreaterThan(firstReopenedAt!!.millis)
    }

    @Test
    fun `reopenedAt is not cleared when the issue is resolved again`() {
        val pricingIssueToken = createResolvedPricingIssueToken()
        reopen(pricingIssueToken)
        val reopenedAt = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken).reopenedAt
        }

        clock.advance(Duration.ofDays(1))
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }

        val row = transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
        }
        assertThat(row.status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        assertThat(row.reopenedAt!!.millis).isEqualTo(reopenedAt!!.millis)
    }

    @Test
    fun `transitionStatus rejects STALE to REJECTED`() {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.STALE,
        ).single()

        assertThatThrownBy {
            transactor.callPrimary { session ->
                ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                    .transitionStatus(session, ProductUniverseProductOptionPriceStatus.REJECTED, clock)
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }

    private fun createResolvedPricingIssueToken(): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
        val pricingIssueToken = pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = Token.generate(),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        ).single()
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.RESOLVED, clock)
        }
        return pricingIssueToken
    }

    private fun reopen(pricingIssueToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>) {
        transactor.callPrimary { session ->
            ProductUniverseProductOptionPriceQueries.findByToken(session, pricingIssueToken)
                .transitionStatus(session, ProductUniverseProductOptionPriceStatus.PENDING, clock)
        }
    }
}
