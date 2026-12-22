package com.faire.carts.v2

import com.faire.carts.CartSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.TestWireAdapterModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.RealDateFormatter
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.localization.DateFormatter
import com.faire.proto.carts.CartItemV2
import com.faire.settings.DefaultSettingsModule
import com.faire.settings.SettingsMutator
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CartItemV2EnhancerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(TestWireAdapterModule)
            install(StringTranslatorModule)
            bind<DateFormatter>().to<RealDateFormatter>()
            install(ActionScopedLocaleKeyModule())
            install(TestSessionDataProviderModule())
        }
    }

    @Inject
    private lateinit var cartItemV2Enhancer: CartItemV2Enhancer

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    private val retailerToken = Token.generate<RETAILER>()

    @BeforeEach
    fun setup() {
        sessionDataProvider.setRetailerUser()
    }

    @Test
    fun `stockLabel is null when experiment is off`() {
        settingsMutator.writeSingleValue(CartSetting.STOCK_LABEL_IN_CART_XP_260420, false)

        val result = enhance(cartItem(availableUnits = 5, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNull()
        assertThat(result.single().settingsToAssignOnView)
            .contains(CartSetting.STOCK_LABEL_IN_CART_XP_260420.name)
    }

    @Test
    fun `settingsToAssignOnView includes low stock setting when label is populated`() {
        val result = enhance(cartItem(availableUnits = 5, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNotNull()
        assertThat(result.single().settingsToAssignOnView)
            .contains(CartSetting.STOCK_LABEL_IN_CART_XP_260420.name)
    }

    @Test
    fun `stockLabel shows only X left for single product with low stock`() {
        val result = enhance(cartItem(availableUnits = 5, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isEqualTo("Only 5 left")
    }

    @Test
    fun `stockLabel shows only 1 left for single unit`() {
        val result = enhance(cartItem(availableUnits = 1, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isEqualTo("Only 1 left")
    }

    @Test
    fun `stockLabel shows cases for case product`() {
        val result = enhance(cartItem(availableUnits = 18, unitMultiplier = 6))

        assertThat(result.single().stockLabel).isEqualTo("Only 3 cases left")
    }

    @Test
    fun `stockLabel shows 1 case for case product with single case`() {
        val result = enhance(cartItem(availableUnits = 6, unitMultiplier = 6))

        assertThat(result.single().stockLabel).isEqualTo("Only 1 case left")
    }

    @Test
    fun `stockLabel shows units for prepack with unitMultiplier 1`() {
        val result = enhance(cartItem(availableUnits = 3, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isEqualTo("Only 3 left")
    }

    @Test
    fun `stockLabel is null when allowSalesWhenOutOfStock is true`() {
        val result = enhance(
            cartItem(availableUnits = 5, unitMultiplier = 1, allowSalesWhenOutOfStock = true),
        )

        assertThat(result.single().stockLabel).isNull()
    }

    @Test
    fun `stockLabel is null when available units is 0`() {
        val result = enhance(cartItem(availableUnits = 0, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNull()
    }

    @Test
    fun `stockLabel is null when available units is null`() {
        val result = enhance(cartItem(availableUnits = null, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNull()
    }

    @Test
    fun `settingsToAssignOnView excludes low stock setting when item is not eligible`() {
        val result = enhance(cartItem(availableUnits = 11, unitMultiplier = 1))

        assertThat(result.single().settingsToAssignOnView)
            .doesNotContain(CartSetting.STOCK_LABEL_IN_CART_XP_260420.name)
    }

    @Test
    fun `stockLabel is populated at threshold boundary`() {
        val result = enhance(cartItem(availableUnits = 10, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isEqualTo("Only 10 left")
    }

    @Test
    fun `stockLabel is null above threshold`() {
        val result = enhance(cartItem(availableUnits = 11, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNull()
    }

    @Test
    fun `stockLabel is null when there is no retailer session`() {
        sessionDataProvider.setLoggedOutUser()

        val result = enhance(cartItem(availableUnits = 5, unitMultiplier = 1))

        assertThat(result.single().stockLabel).isNull()
    }

    private fun cartItem(
        availableUnits: Long?,
        unitMultiplier: Long,
        allowSalesWhenOutOfStock: Boolean = false,
        token: Token<CART_ITEM> = Token.generate(),
    ): CartItemV2 {
        return CartItemV2(
            token = token.id,
            brandToken = Token.generate<BRAND>().id,
            productToken = Token.generate<PRODUCT>().id,
            productOptionToken = "po_test",
            availableUnits = availableUnits,
            unitMultiplier = unitMultiplier,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            name = "Test Product",
            price = moneyOf(1000, "USD"),
            quantity = 1L,
        )
    }

    private fun enhance(
        vararg cartItems: CartItemV2,
    ): List<CartItemV2> {
        return cartItemV2Enhancer.enhance(
            cartItemsV2 = cartItems.toList(),
            badgesByProduct = mapOf(),
            currency = CurrencyUnit.USD,
            retailerToken = retailerToken,
            autoCapitalization = mockk(relaxed = true),
            brandProductPromoPriceCalculator = null,
        )
    }
}
