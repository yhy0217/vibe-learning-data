package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.persistence.Transactor
import com.faire.proto.data.BrandDiscount
import com.faire.proto.data.BrandOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class BrandDiscountQueriesTest {
    @MiskTestModule val module = TestLayoutAppModule()

    @Inject private lateinit var testSetupHelper: TestSetupHelper
    @Inject private lateinit var transactor: Transactor

    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
        brandToken = Token.generate()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is true for a percentage discount on a non-canceled order`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500,
                ),
            ),
        )

        assertThat(hasUsed()).isTrue()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is true for a fixed-amount discount on a non-canceled order`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(500, USD),
                ),
            ),
        )

        assertThat(hasUsed()).isTrue()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is false when the order is canceled`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500,
                ),
            ),
        )

        assertThat(hasUsed()).isFalse()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is false when the discount is not ELEVATE_SIGNUP`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.R2M_REFERRAL,
                    amountBps = 1500,
                ),
            ),
        )

        assertThat(hasUsed()).isFalse()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is false when the retailer currency differs`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(500, USD),
                ),
            ),
        )

        val hasUsedInCad = transactor.callPrimaryReadOnly { session ->
            BrandDiscountQueries.hasUsedFaireDirectPercentageDiscount(
                session = session,
                retailerToken = retailerToken,
                retailerCurrency = CAD,
                brandToken = brandToken,
            )
        }
        assertThat(hasUsedInCad).isFalse()
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount is false for a different brand`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500,
                ),
            ),
        )

        val hasUsedForOtherBrand = transactor.callPrimaryReadOnly { session ->
            BrandDiscountQueries.hasUsedFaireDirectPercentageDiscount(
                session = session,
                retailerToken = retailerToken,
                retailerCurrency = USD,
                brandToken = Token.generate(),
            )
        }
        assertThat(hasUsedForOtherBrand).isFalse()
    }

    @Test
    fun `getUsedDiscountRetailerAmount sums retailer amounts per brand excluding canceled orders`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(300, USD),
                ),
            ),
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(200, USD),
                ),
            ),
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = BrandOrder.State.CANCELED,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(999, USD),
                ),
            ),
        )

        val used = transactor.callPrimaryReadOnly { session ->
            BrandDiscountQueries.getUsedDiscountRetailerAmount(
                session = session,
                retailerToken = retailerToken,
                retailerCurrency = USD,
                brandTokens = setOf(brandToken),
                type = BrandDiscount.Type.ELEVATE_SIGNUP,
            )
        }

        assertThat(used).isEqualTo(mapOf(brandToken to moneyOf(500, USD)))
    }

    @Test
    fun `hasUsedFaireDirectPercentageDiscount ignores item-level discounts`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    amountBps = 1500,
                    orderItemToken = Token.generate<ORDER_ITEM>(),
                ),
            ),
        )

        assertThat(hasUsed()).isFalse()
    }

    @Test
    fun `getUsedDiscountRetailerAmount excludes item-level discounts`() {
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            brandDiscounts = listOf(
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(300, USD),
                ),
                testSetupHelper.buildBrandDiscountEvent(
                    type = BrandDiscount.Type.ELEVATE_SIGNUP,
                    retailerAmount = moneyOf(999, USD),
                    orderItemToken = Token.generate<ORDER_ITEM>(),
                ),
            ),
        )

        val used = transactor.callPrimaryReadOnly { session ->
            BrandDiscountQueries.getUsedDiscountRetailerAmount(
                session = session,
                retailerToken = retailerToken,
                retailerCurrency = USD,
                brandTokens = setOf(brandToken),
                type = BrandDiscount.Type.ELEVATE_SIGNUP,
            )
        }

        assertThat(used).isEqualTo(mapOf(brandToken to moneyOf(300, USD)))
    }

    private fun hasUsed(): Boolean = transactor.callPrimaryReadOnly { session ->
        BrandDiscountQueries.hasUsedFaireDirectPercentageDiscount(
            session = session,
            retailerToken = retailerToken,
            retailerCurrency = USD,
            brandToken = brandToken,
        )
    }
}
