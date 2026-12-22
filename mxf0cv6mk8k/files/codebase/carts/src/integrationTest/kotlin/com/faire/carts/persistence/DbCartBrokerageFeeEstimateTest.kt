package com.faire.carts.persistence

import com.faire.carts.BrokerageFeeEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.BrokerageFeeSource
import com.faire.carts.proto.BrokerageFeeSource.CALCULATED_FALLBACK_FLAT_RATE
import com.faire.carts.proto.BrokerageFeeSource.MODEL_GENERATED
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_BROKERAGE_FEE_ESTIMATE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class DbCartBrokerageFeeEstimateTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var dbCartBrokerageFeeEstimateFactory: DbCartBrokerageFeeEstimate.Factory

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `can insert and retrieve brokerage fee estimate with Hibernate`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()

        // Create and persist brokerage fee estimate
        val estimatedAt = clock.currentDateTime()
        val testHash = "test_cart_items_hash_123"

        transactor.callPrimary { session ->
            val event = createBrokerageFeeEvent(
                cartToken = cartToken,
                brandToken = brandToken,
                cartItemsHash = testHash,
                estimatedBrokerageFeeMinor = 1234L,
                lastEstimatedAt = estimatedAt,
            )
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(event))
        }

        // Retrieve and verify
        withBrokerageFee(cartToken, brandToken) {
            assertThat(this.cartToken).isEqualTo(cartToken)
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(cartItemsHash).isEqualTo(testHash)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1234)
            assertThat(estimatedBrokerageFee.currency).isEqualTo("USD")
            assertThat(estimatePolicy).isEqualTo(MODEL_GENERATED)
            assertThat(lastEstimatedAt).isEqualTo(estimatedAt)
            assertThat(version).isEqualTo(0L)
            assertThat(createdAt).isNotNull()
            assertThat(updatedAt).isNotNull()
        }
    }

    @Test
    fun `query methods retrieve estimates correctly`() {
        val cartToken = Token.generate<CART>()
        val brand1Token = Token.generate<BRAND>()
        val brand2Token = Token.generate<BRAND>()

        // Create estimates for both brands
        transactor.callPrimary { session ->
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(
                session,
                listOf(
                    createBrokerageFeeEvent(
                        cartToken = cartToken,
                        brandToken = brand1Token,
                        cartItemsHash = "hash_brand1",
                    ),
                    createBrokerageFeeEvent(
                        cartToken = cartToken,
                        brandToken = brand2Token,
                        cartItemsHash = "hash_brand2",
                        estimatedBrokerageFeeMinor = 500L,
                        source = CALCULATED_FALLBACK_FLAT_RATE,
                    ),
                ),
            )
        }

        // Test getEstimatesForBrandInCart
        withBrokerageFee(cartToken, brand1Token) {
            assertThat(brandToken).isEqualTo(brand1Token)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1000)
        }

        // Test getEstimatesForBrandsInCart
        transactor.callPrimaryReadOnly { session ->
            val estimates = CartBrokerageFeeEstimateQueries.getEstimatesForBrandsInCart(
                session = session,
                cartToken = cartToken,
                brandTokens = listOf(brand1Token, brand2Token),
            )

            assertThat(estimates).hasSize(2)
            with(estimates.single { it.brandToken == brand1Token }) {
                assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1000L)
                assertThat(estimatePolicy).isEqualTo(MODEL_GENERATED)
            }
            with(estimates.single { it.brandToken == brand2Token }) {
                assertThat(estimatedBrokerageFee.amountCents).isEqualTo(500L)
                assertThat(estimatePolicy).isEqualTo(CALCULATED_FALLBACK_FLAT_RATE)
            }
        }
    }

    @Test
    fun `syncOrCreate handles new and existing entities correctly`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val estimateToken = Token.generate<CART_BROKERAGE_FEE_ESTIMATE>()

        val event1 = createBrokerageFeeEvent(
            cartToken = cartToken,
            brandToken = brandToken,
            token = estimateToken,
            cartItemsHash = "hash_v1",
            estimatedBrokerageFeeMinor = 100L,
        )

        // Create initial estimate
        transactor.callPrimary { session ->
            val created = dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(event1))
            assertThat(created).hasSize(1)
        }

        // Verify creation
        withBrokerageFee(cartToken, brandToken) {
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(100L)
        }

        // Update with newer version
        clock.advance(5, TimeUnit.MINUTES)
        val event2 = event1.copy(
            sourceVersion = 2L,
            estimatedBrokerageFeeMinor = 200L,
        )

        transactor.callPrimary { session ->
            val updated = dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(event2))
            assertThat(updated).hasSize(1)
        }

        // Verify update
        withBrokerageFee(cartToken, brandToken) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(200L)
        }

        // Try to sync with older version - should be skipped
        val event3 = event1.copy(
            sourceVersion = 1L,
            estimatedBrokerageFeeMinor = 150L,
        )

        transactor.callPrimary { session ->
            val skipped = dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(event3))
            assertThat(skipped).isEmpty()
        }

        // Verify no change
        withBrokerageFee(cartToken, brandToken) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(200L)
        }
    }

    @Test
    fun `syncOrCreate updates existing estimate with newer version`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val estimateToken = Token.generate<CART_BROKERAGE_FEE_ESTIMATE>()
        val initialEstimatedAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            val event = createBrokerageFeeEvent(
                token = estimateToken,
                cartToken = cartToken,
                brandToken = brandToken,
                cartItemsHash = "test_hash",
                lastEstimatedAt = initialEstimatedAt,
                estimatedBrokerageFeeMinor = 1000L,
                source = CALCULATED_FALLBACK_FLAT_RATE,
                isDeferred = true,
                sourceVersion = 1L,
            )
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(event))
        }

        clock.advance(1, TimeUnit.HOURS)
        val updatedEstimatedAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            val updatedEvent = createBrokerageFeeEvent(
                token = estimateToken,
                cartToken = cartToken,
                brandToken = brandToken,
                cartItemsHash = "test_hash",
                lastEstimatedAt = updatedEstimatedAt,
                estimatedBrokerageFeeMinor = 1500L,
                source = MODEL_GENERATED,
                isDeferred = false,
                sourceVersion = 2L,
            )
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(updatedEvent))
        }

        // Verify update via syncOrCreate (hash unchanged - same cart items)
        withBrokerageFee(cartToken, brandToken) {
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1500)
            assertThat(lastEstimatedAt).isEqualTo(updatedEstimatedAt)
            assertThat(estimatePolicy).isEqualTo(MODEL_GENERATED)
            assertThat(isDeferred).isFalse()
            assertThat(cartItemsHash).isEqualTo("test_hash")
            assertThat(sourceVersion).isEqualTo(2L)
        }
    }

    @Test
    fun `syncOrCreate preserves identifier when updating existing estimate`() {
        val cartToken = Token.generate<CART>()
        val brandToken = Token.generate<BRAND>()
        val initialToken = Token.generate<CART_BROKERAGE_FEE_ESTIMATE>()
        val newToken = Token.generate<CART_BROKERAGE_FEE_ESTIMATE>()
        val initialEstimatedAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            val initialEvent = createBrokerageFeeEvent(
                token = initialToken,
                cartToken = cartToken,
                brandToken = brandToken,
                cartItemsHash = "stable_hash",
                estimatedBrokerageFeeMinor = 300L,
                lastEstimatedAt = initialEstimatedAt,
                sourceVersion = 1L,
            )
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(initialEvent))
        }

        clock.advance(10, TimeUnit.MINUTES)
        val updatedEstimatedAt = clock.currentDateTime()

        transactor.callPrimary { session ->
            val updatedEvent = createBrokerageFeeEvent(
                token = newToken,
                cartToken = cartToken,
                brandToken = brandToken,
                cartItemsHash = "stable_hash",
                estimatedBrokerageFeeMinor = 900L,
                lastEstimatedAt = updatedEstimatedAt,
                sourceVersion = 2L,
            )
            dbCartBrokerageFeeEstimateFactory.syncOrCreate(session, listOf(updatedEvent))
        }

        transactor.callPrimaryReadOnly { session ->
            val estimates = CartBrokerageFeeEstimateQueries.getEstimatesForBrandInCart(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
            )

            assertThat(estimates).hasSize(1)
        }

        withBrokerageFee(cartToken, brandToken) {
            assertThat(token).isEqualTo(initialToken)
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(900L)
            assertThat(lastEstimatedAt).isEqualTo(updatedEstimatedAt)
            assertThat(cartItemsHash).isEqualTo("stable_hash")
        }
    }

    private fun createBrokerageFeeEvent(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        token: Token<CART_BROKERAGE_FEE_ESTIMATE> = Token.generate(),
        sourceVersion: Long = 1L,
        cartItemsHash: String = "test_hash",
        estimatedBrokerageFeeMinor: Long = 1000L,
        currency: CurrencyUnit = CurrencyUnit.USD,
        source: BrokerageFeeSource = BrokerageFeeSource.MODEL_GENERATED,
        isDeferred: Boolean = false,
        lastEstimatedAt: DateTime = clock.currentDateTime(),
    ): BrokerageFeeEvent {
        return BrokerageFeeEvent(
            token = token,
            sourceVersion = sourceVersion,
            cartToken = cartToken,
            brandToken = brandToken,
            cartItemsHash = cartItemsHash,
            estimatedBrokerageFeeMinor = estimatedBrokerageFeeMinor,
            currency = currency,
            source = source,
            isDeferred = isDeferred,
            lastEstimatedAt = lastEstimatedAt,
        )
    }

    private fun withBrokerageFee(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        block: DbCartBrokerageFeeEstimate.() -> Unit,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCartBrokerageFeeEstimate = CartBrokerageFeeEstimateQueries.getEstimatesForBrandInCart(
                session = session,
                cartToken = cartToken,
                brandToken = brandToken,
            ).single()

            with(dbCartBrokerageFeeEstimate, block)
        }
    }
}
