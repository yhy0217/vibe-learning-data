package com.faire.carts.update

import com.faire.carts.CartItemForTotalPriceConversion
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.env.FakeEnvModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.ConversionRateRetriever
import com.faire.money.FakeConversionRateRetriever
import com.faire.money.TestMoneyChangerModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.LocalDate
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val BRAND_A: Token<BRAND> = Token.generate()
private val BRAND_B: Token<BRAND> = Token.generate()
private val BRAND_CART_A: Token<BRAND_CART> = Token.generate()
private val BRAND_CART_B: Token<BRAND_CART> = Token.generate()
private val CART_ITEM_1: Token<CART_ITEM> = Token.generate()

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandCartDataCalculatorTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeEnvModule)
            install(TestMoneyChangerModule)
            bind<ConversionRateRetriever>().to<FakeConversionRateRetriever>()
        }
    }

    @Inject
    private lateinit var calculator: BrandCartDataCalculator

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @BeforeEach
    fun setup() {
        conversionRateRetriever.configureRate(
            fromCurrency = CurrencyUnit.USD,
            toCurrency = CurrencyUnit.CAD,
            rate = 1.5,
        )
    }

    @Test
    fun `computeInitialSnapshots produces correct totals per brand`() {
        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A, BRAND_B),
            brandCarts = mapOf(
                BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A),
                BRAND_B to createBrandCartState(BRAND_B, BRAND_CART_B),
            ),
            initialSnapshots = calculator.computeInitialSnapshots(
                brandCarts = mapOf(
                    BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A),
                    BRAND_B to createBrandCartState(BRAND_B, BRAND_CART_B),
                ),
                cartItems = listOf(
                    createCartItem(brandToken = BRAND_A, amountCents = 10_00L),
                    createCartItem(brandToken = BRAND_B, amountCents = 20_00L),
                ),
                displayCurrency = CurrencyUnit.USD,
            ),
            allCartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 10_00L),
                createCartItem(brandToken = BRAND_B, amountCents = 20_00L),
            ),
            updatedCartItemTokensByBrand = mapOf(BRAND_A to setOf(CART_ITEM_1)),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.USD,
        )

        with(brandData.single { it.brandToken == BRAND_A }) {
            assertThat(brandCartToken).isEqualTo(BRAND_CART_A)
            assertThat(brandToken).isEqualTo(BRAND_A)
            assertThat(amountTotal).isEqualToUSD(10_00L)
            assertThat(amountAdded).isEqualToUSD(0L)
            assertThat(updatedCartItems).containsExactly(CART_ITEM_1)
        }

        with(brandData.single { it.brandToken == BRAND_B }) {
            assertThat(brandCartToken).isEqualTo(BRAND_CART_B)
            assertThat(brandToken).isEqualTo(BRAND_B)
            assertThat(amountTotal).isEqualToUSD(20_00L)
            assertThat(amountAdded).isEqualToUSD(0L)
            assertThat(updatedCartItems).isEmpty()
        }
    }

    @Test
    fun `computeInitialSnapshots preserves lastUpdatedByRetailerAt through buildUpdatedBrandData`() {
        val snapshots = calculator.computeInitialSnapshots(
            brandCarts = mapOf(
                BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A, lastUpdatedByRetailerAt = DateTime.parse("2025-06-01T12:00:00Z")),
            ),
            cartItems = listOf(createCartItem(brandToken = BRAND_A, amountCents = 10_00L)),
            displayCurrency = CurrencyUnit.USD,
        )

        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A, lastUpdatedByRetailerAt = null)),
            initialSnapshots = snapshots,
            allCartItems = listOf(createCartItem(brandToken = BRAND_A, amountCents = 10_00L)),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(brandData.single().previouslyLastUpdatedByRetailerAt).isEqualTo(DateTime.parse("2025-06-01T12:00:00Z"))
    }

    @Test
    fun `buildUpdatedBrandData falls back to brand cart lastUpdatedByRetailerAt when no snapshot`() {
        val brandCartLastUpdated = DateTime.parse("2025-07-01T10:00:00Z")

        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(
                BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A, lastUpdatedByRetailerAt = brandCartLastUpdated),
            ),
            initialSnapshots = mapOf(),
            allCartItems = listOf(createCartItem(brandToken = BRAND_A, amountCents = 10_00L)),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(brandData.single().previouslyLastUpdatedByRetailerAt).isEqualTo(brandCartLastUpdated)
    }

    @Test
    fun `buildUpdatedBrandData excludes saved-for-later items`() {
        val snapshots = calculator.computeInitialSnapshots(
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            cartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 10_00L),
                createCartItem(brandToken = BRAND_A, amountCents = 30_00L, savedForLater = true),
            ),
            displayCurrency = CurrencyUnit.USD,
        )

        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            initialSnapshots = snapshots,
            allCartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 10_00L),
                createCartItem(brandToken = BRAND_A, amountCents = 20_00L, savedForLater = true),
            ),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(brandData.single().amountTotal).isEqualToUSD(10_00L)
        assertThat(brandData.single().amountAdded).isEqualToUSD(0L)
    }

    @Test
    fun `buildUpdatedBrandData converts items in non-USD currency`() {
        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            initialSnapshots = mapOf(),
            allCartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 10_00L),
                createCartItem(brandToken = BRAND_A, amountCents = 15_00L),
            ),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.CAD,
        )

        assertThat(brandData.single().amountTotal).isEqualToCAD(37_50L)
    }

    @Test
    fun `buildUpdatedBrandData for saved-for-later updated brand returns zero total`() {
        val snapshots = calculator.computeInitialSnapshots(
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            cartItems = listOf(createCartItem(brandToken = BRAND_A, amountCents = 10_00L)),
            displayCurrency = CurrencyUnit.USD,
        )

        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A, savedForLater = true)),
            initialSnapshots = snapshots,
            allCartItems = listOf(createCartItem(brandToken = BRAND_A, amountCents = 10_00L)),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(brandData.single().amountTotal).isEqualToUSD(0L)
        assertThat(brandData.single().amountAdded).isEqualToUSD(-10_00L)
    }

    @Test
    fun `buildUpdatedBrandData returns the amount added per changed cart item`() {
        val raisedItem = Token.generate<CART_ITEM>()
        val unchangedItem = Token.generate<CART_ITEM>()
        val savedItem = Token.generate<CART_ITEM>()
        val addedItem = Token.generate<CART_ITEM>()
        val movedBackItem = Token.generate<CART_ITEM>()
        val inStockKey = BrandCartShipmentKey(isPreorder = false, shipDate = null)
        val savedItemKey = BrandCartShipmentKey(isPreorder = true, shipDate = LocalDate(2026, 12, 1))
        val unchangedItemKey = BrandCartShipmentKey(isPreorder = true, shipDate = LocalDate(2027, 1, 1))
        val snapshots = calculator.computeInitialSnapshots(
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            cartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 10_00L, token = raisedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 25_00L, token = unchangedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 40_00L, token = savedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 50_00L, savedForLater = true, token = movedBackItem),
            ),
            displayCurrency = CurrencyUnit.USD,
        )

        val brandData = calculator.buildUpdatedBrandData(
            updatedBrandTokens = setOf(BRAND_A),
            brandCarts = mapOf(BRAND_A to createBrandCartState(BRAND_A, BRAND_CART_A)),
            initialSnapshots = snapshots,
            allCartItems = listOf(
                createCartItem(brandToken = BRAND_A, amountCents = 30_00L, token = raisedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 25_00L, token = unchangedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 40_00L, savedForLater = true, token = savedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 15_00L, token = addedItem),
                createCartItem(brandToken = BRAND_A, amountCents = 50_00L, token = movedBackItem),
            ),
            updatedCartItemTokensByBrand = mapOf(),
            shipmentKeyByCartItem = mapOf(raisedItem to inStockKey, savedItem to savedItemKey, unchangedItem to unchangedItemKey),
            displayCurrency = CurrencyUnit.USD,
        )

        assertThat(brandData.single().editedShipmentKeys).containsExactlyInAnyOrder(inStockKey, savedItemKey)
        val amountAddedByCartItem = brandData.single().amountAddedByCartItem
        assertThat(amountAddedByCartItem.keys).containsExactlyInAnyOrder(raisedItem, savedItem, addedItem, movedBackItem)
        assertThat(amountAddedByCartItem.getValue(raisedItem)).isEqualToUSD(20_00L)
        assertThat(amountAddedByCartItem.getValue(savedItem)).isEqualToUSD(-40_00L)
        assertThat(amountAddedByCartItem.getValue(addedItem)).isEqualToUSD(15_00L)
        assertThat(amountAddedByCartItem.getValue(movedBackItem)).isEqualToUSD(50_00L)
    }

    private fun createBrandCartState(
        brandToken: Token<BRAND>,
        brandCartToken: Token<BRAND_CART>,
        savedForLater: Boolean = false,
        lastUpdatedByRetailerAt: DateTime? = null,
    ): BrandCartDataCalculator.BrandCartState {
        return BrandCartDataCalculator.BrandCartState(
            brandCartToken = brandCartToken,
            brandToken = brandToken,
            savedForLater = savedForLater,
            lastUpdatedByRetailerAt = lastUpdatedByRetailerAt,
        )
    }

    private fun createCartItem(
        brandToken: Token<BRAND>,
        amountCents: Long,
        savedForLater: Boolean = false,
        token: Token<CART_ITEM> = Token.generate(),
    ): BrandCartDataCalculator.CartItem {
        return BrandCartDataCalculator.CartItem(
            token = token,
            brandToken = brandToken,
            savedForLater = savedForLater,
            totalPriceConversionData = CartItemForTotalPriceConversion(
                price = moneyOf(amountCents, CurrencyUnit.USD),
                quantity = 1L,
                includesTester = false,
                testerPrice = moneyOf(0L, CurrencyUnit.USD),
            ),
        )
    }
}
