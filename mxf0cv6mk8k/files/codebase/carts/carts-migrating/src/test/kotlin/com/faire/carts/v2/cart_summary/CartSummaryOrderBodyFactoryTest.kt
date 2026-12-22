package com.faire.carts.v2.cart_summary

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Brand
import com.faire.proto.data.CartDisclaimerContext
import com.faire.proto.data.CartDisclaimerContext.Surface.SIDE_CART_SUMMARY
import com.faire.proto.data.CartItem
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProtoEstimateShippingOptions
import com.faire.proto.data.ProtoOrderBody
import com.faire.proto.data.ProtoOrderOptions
import com.faire.proto.data.ShippingEstimatePolicy.GUARANTEED_FREE_SHIPPING_ONLY
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartSummaryOrderBodyFactoryTest {
    private val factory = CartSummaryOrderBodyFactory()

    private val cartToken = Token.generate<CART>()
    private val brandToken = Token.generate<BRAND>()
    private val mainCartItem = CartItem(token = "ci_main")
    private val additionalCartItem = CartItem(token = "ci_additional")

    @Test
    fun `builds the order body from carts-side inputs`() {
        val orderBody = factory.create(
            cartToken = cartToken,
            eligibleAndAdditionalCartItems = EligibleAndAdditionalCartItems(
                eligibleCartItems = listOf(mainCartItem),
                additionalCartItems = listOf(additionalCartItem),
            ),
            brandsByToken = mapOf(brandToken to Brand(token = brandToken.id)),
            insiderBenefitsByBrandToken = mapOf(brandToken to InsiderBrandBenefits()),
            shippingAddressToken = null,
            instrumentLinkToken = null,
            requestedShipDatesByBrandToken = mapOf(brandToken.id to 123L),
            promoCodes = listOf("SAVE10"),
            estimateShipping = true,
            displayCurrency = CurrencyUnit.EUR,
            isDutiesTaxesFeesRefreshEnabled = false,
            isSideCart = false,
            requestedBrandTokens = listOf(),
        )

        assertThat(orderBody).isEqualTo(
            ProtoOrderBody(
                mainCartItems = listOf(mainCartItem),
                additionalIndividualCartItems = listOf(additionalCartItem),
                brandsByToken = mapOf(brandToken.id to Brand(token = brandToken.id)),
                insiderBenefitsByBrandToken = mapOf(brandToken.id to InsiderBrandBenefits()),
                displayCurrencyCode = "EUR",
                cartToken = cartToken.id,
                options = ProtoOrderOptions(
                    requestedShipDatesByBrandToken = mapOf(brandToken.id to 123L),
                    promoCodes = listOf("SAVE10"),
                    estimateIndividualOrders = true,
                    withInsiderBenefitUpsell = false,
                    estimateShippingOptions = ProtoEstimateShippingOptions(
                        estimateShipping = true,
                        cacheShippingEstimate = false,
                        shippingEstimatePolicy = GUARANTEED_FREE_SHIPPING_ONLY,
                        isUpfunnel = false,
                        skipFaireFundedGuaranteedShipping = true,
                    ),
                    refreshDutiesTaxesFees = false,
                ),
            ),
        )
    }

    @Test
    fun `leaves customizations off the cart items`() {
        val customization = ItemCustomization(
            token = Token.generate<ITEM_CUSTOMIZATION>().id,
            productCustomizationToken = Token.generate<PRODUCT_CUSTOMIZATION>().id,
            type = CustomizationType.TEXT,
            value_ = "Main Street Gifts",
            additionalCharge = moneyOf(2_50, CurrencyUnit.USD),
        )
        val customizedMainCartItem = mainCartItem.copy(brandToken = brandToken.id, customizations = listOf(customization))
        val customizedAdditionalCartItem = additionalCartItem.copy(customizations = listOf(customization))

        val orderBody = create(
            eligibleAndAdditionalCartItems = EligibleAndAdditionalCartItems(
                eligibleCartItems = listOf(customizedMainCartItem),
                additionalCartItems = listOf(customizedAdditionalCartItem),
            ),
        )

        assertThat(orderBody.mainCartItems).containsExactly(customizedMainCartItem.copy(customizations = listOf()))
        assertThat(orderBody.additionalIndividualCartItems)
            .containsExactly(customizedAdditionalCartItem.copy(customizations = listOf()))
    }

    @Test
    fun `asks for a duties refresh when it is enabled`() {
        val orderBody = create(isDutiesTaxesFeesRefreshEnabled = true)

        assertThat(orderBody.options?.refreshDutiesTaxesFees).isTrue()
    }

    @Test
    fun `asks for the side-cart disclaimer for the request's brand filter on a side-cart request`() {
        val orderBody = create(isSideCart = true, requestedBrandTokens = listOf(brandToken))

        assertThat(orderBody.options?.cartDisclaimers).isEqualTo(
            CartDisclaimerContext(surface = SIDE_CART_SUMMARY, brandTokens = listOf(brandToken.id)),
        )
    }

    @Test
    fun `carries the resolved shipping address and instrument tokens when present`() {
        val shippingAddressToken = Token.generate<ADDRESS>()
        val instrumentLinkToken = Token.generate<INSTRUMENT_LINK>()

        val orderBody = create(shippingAddressToken = shippingAddressToken, instrumentLinkToken = instrumentLinkToken)

        assertThat(orderBody.shippingAddressToken).isEqualTo(shippingAddressToken.id)
        assertThat(orderBody.instrumentLinkToken).isEqualTo(instrumentLinkToken.id)
    }

    @Test
    fun `never writes the shipping estimate cache`() {
        val orderBody = create(estimateShipping = true)

        assertThat(orderBody.options?.estimateShippingOptions?.cacheShippingEstimate).isFalse()
    }

    private fun create(
        eligibleAndAdditionalCartItems: EligibleAndAdditionalCartItems = EligibleAndAdditionalCartItems(listOf(), listOf()),
        shippingAddressToken: Token<ADDRESS>? = null,
        instrumentLinkToken: Token<INSTRUMENT_LINK>? = null,
        estimateShipping: Boolean = false,
        isDutiesTaxesFeesRefreshEnabled: Boolean = false,
        isSideCart: Boolean = false,
        requestedBrandTokens: List<Token<BRAND>> = listOf(),
    ): ProtoOrderBody {
        return factory.create(
            cartToken = cartToken,
            eligibleAndAdditionalCartItems = eligibleAndAdditionalCartItems,
            brandsByToken = mapOf(),
            insiderBenefitsByBrandToken = mapOf(),
            shippingAddressToken = shippingAddressToken,
            instrumentLinkToken = instrumentLinkToken,
            requestedShipDatesByBrandToken = mapOf(),
            promoCodes = listOf(),
            estimateShipping = estimateShipping,
            displayCurrency = CurrencyUnit.USD,
            isDutiesTaxesFeesRefreshEnabled = isDutiesTaxesFeesRefreshEnabled,
            isSideCart = isSideCart,
            requestedBrandTokens = requestedBrandTokens,
        )
    }
}
