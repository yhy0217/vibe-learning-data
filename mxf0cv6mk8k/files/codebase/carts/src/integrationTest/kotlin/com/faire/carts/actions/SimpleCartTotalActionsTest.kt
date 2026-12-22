package com.faire.carts.actions

import com.faire.carts.CartBasicInfoService
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.proto.GetCartTotalRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.carts.test.ProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.money.withOriginalAmount
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class SimpleCartTotalActionsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var getCartTotalAction: GetCartTotalAction

    @Inject
    private lateinit var getBrandCartAmountsAction: GetBrandCartAmountsAction

    @Inject
    private lateinit var cartBasicInfoService: CartBasicInfoService

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `get cart totals`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get()
            .setUnitMultiplier(5)
            .setPricesByWholesale(100_00L)
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(4)
            .setPricesByWholesale(20_00L)
            .build(brand2)
        val product3 = productBuilderProvider.get()
            .setUnitMultiplier(6)
            .setPricesByWholesale(80_00L)
            .setTesterPriceCents(11_00L)
            .build(brand1)
        val product4 = productBuilderProvider.get()
            .setUnitMultiplier(36)
            .setPricesByWholesale(1_02L)
            .build(brand2)

        retailerUser.addToCart(product1, product2, product3, product4)

        val totalResponse = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD),
        )
        with(totalResponse) {
            assertThat(amount).isEqualToUSD(1107_72L)
            // 5 * 100 + 4 * 20 + 6 * 80 + 11 + 36 * 1.02, tester price included
            assertThat(maxItemAmount).isEqualToUSD(100_00L)
            // these 2 prices are equal to the prices as written down below
            assertThat(totalsByBrand[brand1.token.id]).isEqualToUSD(991_00L)
            assertThat(totalsByBrand[brand2.token.id]).isEqualToUSD(116_72L)
        }
        val brandCartAmounts1 = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(cartToken.id, CurrencyUnit.USD, false, listOf(brand1.token.id)),
        )
        with(brandCartAmounts1.cartAmountsByBrand.entries.single()) {
            assertThat(key).isEqualTo(brand1.token.id)
            assertThat(value.amount).isEqualToUSD(991_00L) // 5 * 100 + 6 * 80 + 11, tester price included
            assertThat(value.maxItemAmount).isEqualToUSD(100_00L)
        }
        val brandCartAmounts = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(
                token = cartToken.id,
                currency = CurrencyUnit.USD,
                brandTokens = listOf(brand1.token.id, brand2.token.id),
            ),
        )
        assertThat(brandCartAmounts.cartAmountsByBrand.entries).hasSize(2)
        with(brandCartAmounts.cartAmountsByBrand.entries.single { it.key == brand1.token.id }) {
            assertThat(key).isEqualTo(brand1.token.id)
            assertThat(value.amount).isEqualToUSD(991_00L)
            assertThat(value.maxItemAmount).isEqualToUSD(100_00L)
        }
        with(brandCartAmounts.cartAmountsByBrand.entries.single { it.key == brand2.token.id }) {
            assertThat(key).isEqualTo(brand2.token.id)
            assertThat(value.amount).isEqualToUSD(116_72L) // 4 * 20 + 36 * 1.02
            assertThat(value.maxItemAmount).isEqualToUSD(20_00)
        }
        val brandCartAmountsAll = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(
                token = cartToken.id,
                currency = CurrencyUnit.USD,
            ),
        )
        assertThat(brandCartAmountsAll).isEqualTo(brandCartAmounts)

        val brand1Response = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(
                token = cartToken.id,
                brandTokens = listOf(brand1.token.id),
                currency = CurrencyUnit.USD,
            ),
        )
        with(brand1Response) {
            assertThat(amount).isEqualToUSD(991_00L) // 5 * 100 + 6 * 80 + 11, tester price included
            assertThat(maxItemAmount).isEqualToUSD(100_00L)
            assertThat(totalsByBrand[brand1.token.id]).isEqualToUSD(991_00L)
            assertThat(totalsByBrand[brand2.token.id]).isNull()
        }

        val brand2Response = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(
                token = cartToken.id,
                brandTokens = listOf(brand2.token.id),
                currency = CurrencyUnit.USD,
            ),
        )
        with(brand2Response) {
            assertThat(amount).isEqualToUSD(116_72L) // 4 * 20 + 36 * 1.02
            assertThat(maxItemAmount).isEqualToUSD(20_00L)
            assertThat(totalsByBrand[brand1.token.id]).isNull()
            assertThat(totalsByBrand[brand2.token.id]).isEqualToUSD(116_72L)
        }

        conversionRateRetriever.configureRate(USD, EUR, 10.0)

        val totalResponseEUR = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.EUR),
        )
        with(totalResponseEUR) {
            assertThat(amount).isEqualToEUR(11077_20L)
            assertThat(maxItemAmount).isEqualTo(moneyOf(1000_00L, EUR).withOriginalAmount(moneyOf(100_00L, USD)))
        }

        val brand1ResponseEUR = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(
                token = cartToken.id,
                brandTokens = listOf(brand1.token.id),
                currency = CurrencyUnit.EUR,
            ),
        )
        with(brand1ResponseEUR) {
            assertThat(amount).isEqualToEUR(9910_00L)
            assertThat(maxItemAmount).isEqualTo(moneyOf(1000_00L, EUR).withOriginalAmount(moneyOf(100_00L, USD)))
        }
        val brandCartAmountsEUR = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(
                token = cartToken.id,
                brandTokens = listOf(brand1.token.id),
                currency = CurrencyUnit.EUR,
            ),
        )
        with(brandCartAmountsEUR.cartAmountsByBrand.entries.single()) {
            assertThat(key).isEqualTo(brand1.token.id)
            assertThat(value.amount).isEqualToEUR(9910_00L)
            assertThat(value.maxItemAmount).isEqualTo(moneyOf(1000_00L, EUR).withOriginalAmount(moneyOf(100_00L, USD)))
        }

        val brand2ResponseEUR = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(
                token = cartToken.id,
                brandTokens = listOf(brand2.token.id),
                currency = CurrencyUnit.EUR,
            ),
        )
        with(brand2ResponseEUR) {
            assertThat(amount).isEqualToEUR(1167_20L)
            assertThat(maxItemAmount).isEqualTo(moneyOf(200_00L, EUR).withOriginalAmount(moneyOf(20_00L, USD)))
        }
    }

    @Test
    fun `brand cart amounts include the cart version`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val brand = testSetupHelper.createBrand()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(10_00L)
            .build(brand)
        retailerUser.addToCart(product)

        val brandCartAmounts = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(token = cartToken.id, currency = CurrencyUnit.USD),
        )

        assertThat(brandCartAmounts.cartAmountsByBrand).containsOnlyKeys(brand.token.id)
        assertThat(brandCartAmounts.cartVersion).isEqualTo(cartBasicInfoService.getCartBasicInfo(cartToken).version)
    }

    @Test
    fun `brand cart amounts have no cart version when the cart does not exist`() {
        val brandCartAmounts = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(token = Token.generate<CART>().id, currency = CurrencyUnit.USD),
        )

        assertThat(brandCartAmounts.cartAmountsByBrand).isEmpty()
        assertThat(brandCartAmounts.cartVersion).isNull()
    }

    @Test
    fun `item-level saved for later items are excluded from cart totals`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(10_00L)
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(25_00L)
            .build(brand2)

        retailerUser.addToCart(product1)
        val savedItemToken = retailerUser.addToCart(product2).singleAddedItemToken()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = savedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(getCartTotalAction.GetCartTotal(GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD))) {
            assertThat(amount).isEqualToUSD(10_00L)
            assertThat(totalsByBrand).containsOnlyKeys(brand1.token.id)
        }

        val brandCartAmounts = getBrandCartAmountsAction.GetBrandCartAmounts(
            GetBrandCartAmountsRequest(token = cartToken.id, currency = CurrencyUnit.USD),
        )
        assertThat(brandCartAmounts.cartAmountsByBrand).containsOnlyKeys(brand1.token.id)
    }

    @Test
    fun `saved for later items are excluded from cart totals with or without a session`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val brand1 = testSetupHelper.createBrand()
        val product1 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(10_00L)
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(25_00L)
            .build(brand1)

        retailerUser.addToCart(product1)
        val savedItemToken = retailerUser.addToCart(product2).singleAddedItemToken()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = savedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        val noSessionResponse = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD),
        )
        assertThat(noSessionResponse.amount).isEqualToUSD(10_00L)

        val inSessionResponse = retailerUser.inSession {
            getCartTotalAction.GetCartTotal(GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD))
        }
        assertThat(inSessionResponse.amount).isEqualToUSD(10_00L)
    }

    @Test
    fun `get cart totals by brand currency`() {
        val retailerUser = retailerUserTesterFactory.create()
        val cartToken = retailerUser.cartToken
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand(shopCurrency = EUR)
        val product1 = productBuilderProvider.get()
            .setUnitMultiplier(5)
            .setPricesByWholesale(100_00L)
            .build(brand1)
        val product2 = productBuilderProvider.get()
            .setUnitMultiplier(4)
            .setPricesByWholesale(20_00L)
            .build(brand2)
        val product3 = productBuilderProvider.get()
            .setUnitMultiplier(6)
            .setPricesByWholesale(80_00L)
            .setTesterPriceCents(11_00L)
            .build(brand1)
        val product4 = productBuilderProvider.get()
            .setUnitMultiplier(36)
            .setPricesByWholesale(1_02L)
            .build(brand2)

        retailerUser.addToCart(product1, product2, product3, product4)

        val totalResponse = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD),
        )
        conversionRateRetriever.configureRate(USD, EUR, 10.0)
        with(totalResponse) {
            assertThat(amount).isEqualToUSD(1107_72L)
            // 5 * 100 + 4 * 20 + 6 * 80 + 11 + 36 * 1.02, tester price included
            assertThat(maxItemAmount).isEqualToUSD(100_00L)
            // these 2 prices are equal to the prices as written down below
            assertThat(totalsByBrand[brand1.token.id]).isEqualToUSD(991_00L)
            assertThat(totalsByBrand[brand2.token.id]).isEqualToUSD(116_72L)
        }
        val localCurrencyResponse = getCartTotalAction.GetCartTotal(
            GetCartTotalRequest(token = cartToken.id, currency = CurrencyUnit.USD, useBrandCurrencies = true),
        )
        with(localCurrencyResponse) {
            assertThat(amount).isEqualToUSD(1107_72L)
            // 5 * 100 + 4 * 20 + 6 * 80 + 11 + 36 * 1.02, tester price included
            assertThat(maxItemAmount).isEqualToUSD(100_00L)
            // these 2 prices are equal to the prices as written down below
            assertThat(totalsByBrand[brand1.token.id]).isEqualToUSD(991_00L)
            assertThat(totalsByBrand[brand2.token.id]).isEqualToEUR(1167_20L) // 116.72 USD * 10
        }
    }
}
