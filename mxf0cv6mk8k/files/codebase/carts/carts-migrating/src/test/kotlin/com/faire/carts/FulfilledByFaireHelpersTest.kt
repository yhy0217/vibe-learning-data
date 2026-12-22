package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceDoubleDashWindowCalculator
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.money.MoneyChanger
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.CartItem
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireHelpersTest {

    private val faireFulfillmentEligibilityChecker = mockk<FaireFulfillmentEligibilityChecker>()
    private val moneyChanger = mockk<MoneyChanger>()
    private val faireSourceMinimumOrderAmountResolver = mockk<FaireSourceMinimumOrderAmountResolver>()
    private val faireSourceDoubleDashWindowCalculator = mockk<FaireSourceDoubleDashWindowCalculator>()

    private val helpers = FulfilledByFaireHelpers(
        faireFulfillmentEligibilityChecker = faireFulfillmentEligibilityChecker,
        moneyChanger = moneyChanger,
        faireSourceMinimumOrderAmountResolver = faireSourceMinimumOrderAmountResolver,
        faireSourceDoubleDashWindowCalculator = faireSourceDoubleDashWindowCalculator,
    )

    @BeforeEach
    fun setUp() {
        every { faireSourceDoubleDashWindowCalculator.isCurrentRetailerInDoubleDashWindow() } returns false
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout returns false when retailer is not fbf benefits retailer`() {
        val retailer = getRetailer()
        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns false

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = listOf(),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout returns true when total exceeds minimum in same currency`() {
        val retailer = getRetailer()
        val minimumThreshold = moneyOf(10000L, CurrencyUnit.USD) // $100
        val brandCarts = listOf(
            getBrandCart(
                items = listOf(
                    getCartItem(totalPrice = FaireMoney(amountCents = 6000L, currency = "USD")),
                    getCartItem(totalPrice = FaireMoney(amountCents = 5000L, currency = "USD")),
                ),
            ),
        )

        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns minimumThreshold
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers {
            firstArg<FaireMoney>()
        }

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout returns false when total is below minimum`() {
        val retailer = getRetailer()
        val minimumThreshold = moneyOf(10000L, CurrencyUnit.USD) // $100
        val brandCarts = listOf(
            getBrandCart(
                items = listOf(
                    getCartItem(totalPrice = FaireMoney(amountCents = 3000L, currency = "USD")),
                    getCartItem(totalPrice = FaireMoney(amountCents = 2000L, currency = "USD")),
                ),
            ),
        )

        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns minimumThreshold
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers {
            firstArg<FaireMoney>()
        }

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout handles mixed currencies correctly`() {
        val retailer = getRetailer()
        val minimumThreshold = moneyOf(10000L, CurrencyUnit.USD) // $100 USD
        val brandCarts = listOf(
            getBrandCart(
                items = listOf(
                    // CAD item worth 6000 CAD cents = ~$45 USD at 1.33 conversion rate
                    getCartItem(totalPrice = FaireMoney(amountCents = 6000L, currency = "CAD")),
                    // USD item worth $60 USD
                    getCartItem(totalPrice = FaireMoney(amountCents = 6000L, currency = "USD")),
                ),
            ),
        )

        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns minimumThreshold
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers {
            val money = firstArg<FaireMoney>()
            if (money.currency == "CAD") {
                // Convert CAD to USD at ~1.33 rate: 6000 CAD cents = 4511 USD cents (~$45)
                FaireMoney(amountCents = 4511L, currency = "USD")
            } else {
                money
            }
        }

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        // Total: ~$45 + $60 = ~$105 > $100 minimum
        assertThat(result).isTrue()
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout skips non-fbf benefit brand carts`() {
        val retailer = getRetailer()
        val minimumThreshold = moneyOf(10000L, CurrencyUnit.USD) // $100
        val brandCarts = listOf(
            getBrandCart(
                items = listOf(
                    getCartItem(totalPrice = FaireMoney(amountCents = 15000L, currency = "USD")),
                ),
                fulfilledByFaireBenefitsType = null, // Not an FBF benefits cart
            ),
        )

        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every { faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD) } returns minimumThreshold

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = retailer,
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        // Should be false because no FBF benefit items were counted
        assertThat(result).isFalse()
    }

    @Test
    fun `isFbfBenefitBrandsReadyForCheckout returns true below minimum when in Double Dash window`() {
        val brandCarts = listOf(
            getBrandCart(items = listOf(getCartItem(totalPrice = FaireMoney(amountCents = 30_00L, currency = "USD")))),
        )

        every { faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(any<Retailer>()) } returns true
        every {
            faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(CurrencyUnit.USD)
        } returns moneyOf(100_00L, CurrencyUnit.USD)
        every { moneyChanger.convert(any<FaireMoney>(), CurrencyUnit.USD) } answers { firstArg<FaireMoney>() }
        every { faireSourceDoubleDashWindowCalculator.isCurrentRetailerInDoubleDashWindow() } returns true

        val result = helpers.isFbfBenefitBrandsReadyForCheckout(
            retailer = getRetailer(),
            retailerCurrency = CurrencyUnit.USD,
            brandCarts = brandCarts,
        )

        assertThat(result).isTrue()
    }

    private fun getRetailer(): Retailer = Retailer(
        token = Token.generate<RETAILER>().id,
        currency = "USD",
    )

    private fun getBrandCart(
        items: List<CartItem>,
        fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType? = FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
    ): BrandCart = BrandCart(
        brandToken = Token.generate<BRAND>().id,
        items = items,
        fulfilledByFaireBenefitsType =
        fulfilledByFaireBenefitsType,
    )

    private fun getCartItem(totalPrice: FaireMoney?): CartItem = CartItem(
        token = Token.generate<CART_ITEM>().id,
        totalPrice = totalPrice,
    )
}
