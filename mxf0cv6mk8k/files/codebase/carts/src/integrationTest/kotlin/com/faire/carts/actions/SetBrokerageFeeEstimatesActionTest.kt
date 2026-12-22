package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.CartBrokerageFeeEstimateQueries
import com.faire.carts.persistence.DbCartBrokerageFeeEstimate
import com.faire.carts.proto.BrokerageFeeEstimate
import com.faire.carts.proto.BrokerageFeeSource
import com.faire.carts.proto.BrokerageFeeSource.CALCULATED_FALLBACK_FLAT_RATE
import com.faire.carts.proto.BrokerageFeeSource.MODEL_GENERATED
import com.faire.carts.proto.SetBrokerageFeeEstimatesRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_BROKERAGE_FEE_ESTIMATE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SetBrokerageFeeEstimatesActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var setBrokerageFeeEstimatesAction: SetBrokerageFeeEstimatesAction

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `DbCartBrokerageFeeEstimates are synced or created`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        val estimate1 = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            sourceVersion = 1L,
            amountCents = 1000L,
            source = CALCULATED_FALLBACK_FLAT_RATE,
            isDeferred = true,
            cartItemsHash = "hash_v1",
        )

        // Create estimate1.
        setBrokerageFeeEstimatesAction.SetBrokerageFeeEstimates(
            SetBrokerageFeeEstimatesRequest(estimates = listOf(estimate1)),
        )

        with(getEstimate(retailerUser.cartToken, brand.token)) {
            assertThat(sourceVersion).isEqualTo(1L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1000L)
            assertThat(estimatePolicy).isEqualTo(CALCULATED_FALLBACK_FLAT_RATE)
            assertThat(isDeferred).isTrue()
            assertThat(cartItemsHash).isEqualTo("hash_v1")
        }

        clock.advance(5, TimeUnit.MINUTES)

        // Update estimate1 with ML result.
        val estimateToken = estimate1.token!!.toToken<CART_BROKERAGE_FEE_ESTIMATE>()
        val estimate2 = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            token = estimateToken,
            sourceVersion = 2L,
            amountCents = 1350L,
            source = MODEL_GENERATED,
            isDeferred = false,
            cartItemsHash = "hash_v1",
        )

        setBrokerageFeeEstimatesAction.SetBrokerageFeeEstimates(
            SetBrokerageFeeEstimatesRequest(estimates = listOf(estimate2)),
        )

        with(getEstimate(retailerUser.cartToken, brand.token)) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1350L)
            assertThat(estimatePolicy).isEqualTo(MODEL_GENERATED)
            assertThat(isDeferred).isFalse()
            assertThat(cartItemsHash).isEqualTo("hash_v1")
        }
    }

    @Test
    fun `older version updates are ignored`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get().build(brand)

        retailerUser.addToCart(product)

        val estimateToken = Token.generate<CART_BROKERAGE_FEE_ESTIMATE>()

        // Create version 2.
        val newerEstimate = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            token = estimateToken,
            sourceVersion = 2L,
            amountCents = 2000L,
            cartItemsHash = "hash",
        )

        setBrokerageFeeEstimatesAction.SetBrokerageFeeEstimates(
            SetBrokerageFeeEstimatesRequest(estimates = listOf(newerEstimate)),
        )

        // Attempt to sync older version 1.
        val olderEstimate = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            token = estimateToken,
            sourceVersion = 1L,
            amountCents = 1500L,
            cartItemsHash = "hash",
        )

        setBrokerageFeeEstimatesAction.SetBrokerageFeeEstimates(
            SetBrokerageFeeEstimatesRequest(estimates = listOf(olderEstimate)),
        )

        with(getEstimate(retailerUser.cartToken, brand.token)) {
            assertThat(sourceVersion).isEqualTo(2L)
            assertThat(estimatedBrokerageFee.amountCents).isEqualTo(2000L)
        }
    }

    @Test
    fun `multiple brand estimates are handled in single request`() {
        val retailerUser = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get().build(brand1)
        val product2 = productBuilderProvider.get().build(brand2)

        retailerUser.addToCart(product1)
        retailerUser.addToCart(product2)

        val estimate1 = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand1.token,
            amountCents = 800L,
            source = MODEL_GENERATED,
            isDeferred = false,
            cartItemsHash = "hash_brand1",
        )

        val estimate2 = createBrokerageFeeEstimate(
            cartToken = retailerUser.cartToken,
            brandToken = brand2.token,
            amountCents = 1200L,
            source = CALCULATED_FALLBACK_FLAT_RATE,
            isDeferred = true,
            cartItemsHash = "hash_brand2",
        )

        setBrokerageFeeEstimatesAction.SetBrokerageFeeEstimates(
            SetBrokerageFeeEstimatesRequest(estimates = listOf(estimate1, estimate2)),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbEstimates = CartBrokerageFeeEstimateQueries.getEstimatesForBrandsInCart(
                session = session,
                cartToken = retailerUser.cartToken,
                brandTokens = listOf(brand1.token, brand2.token),
            )

            assertThat(dbEstimates).hasSize(2)

            with(dbEstimates.single { it.brandToken == brand1.token }) {
                assertThat(estimatedBrokerageFee.amountCents).isEqualTo(800L)
                assertThat(estimatePolicy).isEqualTo(MODEL_GENERATED)
                assertThat(isDeferred).isFalse()
            }

            with(dbEstimates.single { it.brandToken == brand2.token }) {
                assertThat(estimatedBrokerageFee.amountCents).isEqualTo(1200L)
                assertThat(estimatePolicy).isEqualTo(CALCULATED_FALLBACK_FLAT_RATE)
                assertThat(isDeferred).isTrue()
            }
        }
    }

    private fun createBrokerageFeeEstimate(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
        token: Token<CART_BROKERAGE_FEE_ESTIMATE> = Token.generate(),
        sourceVersion: Long = 1L,
        amountCents: Long = 1000L,
        source: BrokerageFeeSource = MODEL_GENERATED,
        isDeferred: Boolean = false,
        cartItemsHash: String = "test_hash",
    ): BrokerageFeeEstimate {
        return BrokerageFeeEstimate(
            token = token.id,
            cartToken = cartToken.id,
            brandToken = brandToken.id,
            sourceVersion = sourceVersion,
            expectedFee = moneyOf(amountCents, CurrencyUnit.USD),
            source = source,
            isDeferred = isDeferred,
            cartItemsHash = cartItemsHash,
            lastEstimatedAt = clock.currentTimeMillis(),
        )
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun getEstimate(
        cartToken: Token<CART>,
        brandToken: Token<BRAND>,
    ): DbCartBrokerageFeeEstimate = transactor.callPrimaryReadOnly { session ->
        CartBrokerageFeeEstimateQueries.getEstimatesForBrandInCart(
            session = session,
            cartToken = cartToken,
            brandToken = brandToken,
        ).single()
    }
}
