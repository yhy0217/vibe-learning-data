package com.faire.shipments.producers

import com.faire.carts.CoreCartSetting.ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103
import com.faire.carts.producers.ResolvedRetailerShipToAddress
import com.faire.carts.producers.qualifiers.RequestedShipDates
import com.faire.carts.producers.qualifiers.SupportsGuaranteedShipping
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.CurrentUser
import com.faire.core.time.Clock
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.CartItem
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.settings.Settings
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimator.ProductOptionShippingInfo
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class GuaranteedShippingCostsEstimateRequestProducer @Inject constructor(
    private val clock: Clock,
    private val moneyChanger: MoneyChanger,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        cartItemsV2: List<CartItemV2>,
        cartItems: List<CartItem>,
        cartRetailer: CartRetailer,
        retailerShipToAddress: ResolvedRetailerShipToAddress,
        @CurrentUser currencyUnit: CurrencyUnit,
        products: Map<Token<TokenType.PRODUCT>, CartProductForCartRetrieval>,
        @SupportsGuaranteedShipping supportsGuaranteedShipping: Map<Token<BRAND>, Boolean>,
        brands: Map<Token<BRAND>, CartBrand>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        @RequestedShipDates requestedShipDates: Map<String, Long>,
    ): ShippingCostEstimateRequest {
        val now = clock.currentDateTime()
        val useCombinedShipmentWindows = settings.get(
            cartRetailer.token,
            ENABLE_ONE_SHIPMENT_PER_SHIP_DATE_RETAILER_261103,
        )
        val brandsWithCombinedShipmentWindows = if (useCombinedShipmentWindows) {
            brandStatsByBrandToken.filterValues { it.shipments != null }.keys
        } else {
            setOf()
        }
        val cartItemsByToken = cartItems.associateBy { it.token!!.toToken<CART_ITEM>() }
        val estimateItems = cartItemsV2
            .asSequence()
            .filter { it.savedForLater != true && (it.quantity ?: 0) > 0 }
            .mapNotNull { cartItemV2 ->
                val brandToken = cartItemV2.brandToken!!.toToken<BRAND>()

                if (supportsGuaranteedShipping[brandToken] != true) {
                    return@mapNotNull null
                }

                val brand = brands.getValue(cartItemV2.brandToken!!.toToken())
                val product = products.getValue(cartItemV2.productToken!!.toToken())
                val cartItem = cartItemsByToken[cartItemV2.token!!.toToken()]
                val combineWindowsForBrand = brandToken in brandsWithCombinedShipmentWindows
                val isActivePreorderShipment = CartShipmentFreeShippingEstimateWindowResolver.isActivePreorderShipment(
                    useCombinedShipmentWindows = combineWindowsForBrand,
                    expectedShipDate = cartItemV2.expectedShipDate,
                    expectedShipWindowDays = cartItemV2.expectedShipWindowDays,
                    preordered = cartItem?.preordered == true,
                    now = now,
                )
                val shippingWindow = if (isActivePreorderShipment) {
                    ShippingWindow.from(cartItemV2.expectedShipDate, cartItemV2.expectedShipWindowDays)
                } else {
                    val requestedShippingDate = requestedShipDates[brand.token.id]
                    ShippingWindow.from(expectedShipDate = requestedShippingDate, expectedShipWindowDays = 0)
                }

                CartShipmentFreeShippingEstimateWindowResolver.CartShipmentFreeShippingEstimateItem(
                    productOptionShippingInfo = ProductOptionShippingInfo(
                        brandToken = cartItemV2.brandToken!!.toToken(),
                        productToken = cartItemV2.productToken!!.toToken(),
                        productOptionToken = cartItemV2.productOptionToken!!.toToken(),
                        productOptionWholesalePrice = cartItemV2.price!!,
                        productOptionWholesalePriceRetailerCurrency = moneyChanger.convert(
                            cartItemV2.price!!,
                            currencyUnit,
                        ),
                        productOptionQuantity = cartItemV2.quantity!!,
                        productOptionBrandShipsFromCountry = brand.shipsFrom,
                        taxonomyTypeToken = product.taxonomyTypeToken,
                        isProductPreorderable = product.preorderable,
                        shippingWindow = shippingWindow,
                    ),
                    isActivePreorderShipment = isActivePreorderShipment,
                )
            }
            .toList()

        val productOptionsInfo = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = brandsWithCombinedShipmentWindows,
            items = estimateItems,
        )

        val shippingAddress = if (cartRetailer.shippingCountry != null) {
            ShippingCostEstimateAddress(
                // We only need the country and state for guaranteed shipping cost estimation so the rest of these fields
                // can be filled in as `null`
                country = cartRetailer.shippingCountry.iso3166alpha3,
                stateOrProvince = cartRetailer.shippingStateOrProvince,
            )
        } else {
            retailerShipToAddress.value?.toShippingCostEstimateAddress()
        }

        return ShippingCostEstimateRequest(
            retailerToken = cartRetailer.token,
            retailerCurrency = currencyUnit,
            cartToken = cartRetailer.cartToken,
            shippingAddress = shippingAddress,
            productOptionsInfoByBrandShippingWindow = productOptionsInfo.groupBy { productOptionInfo ->
                BrandAndShippingWindow(productOptionInfo.brandToken, productOptionInfo.shippingWindow)
            },
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FREE_SHIPPING_ONLY,
        )
    }
}
