package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.orders.CalculatedTaxItem
import com.faire.orders.FakeInternalOrderCalculatorServiceApi
import com.faire.orders.toProto
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.CartDisclaimerResult
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutInstrumentData
import com.faire.proto.data.ProtoCheckoutShippingAndBanner
import com.faire.proto.data.ProtoCheckoutShippingAndBanner.LightweightShippingDisclaimerType
import com.faire.proto.data.ProtoCheckoutSignatures
import com.faire.proto.data.ProtoCheckoutSummaryResult
import com.faire.proto.data.ProtoCheckoutUpsellDecision
import com.faire.proto.data.ProtoDutiesTaxesFees
import com.faire.proto.data.ProtoEstimatedBrandTaxDetails
import com.faire.proto.data.ProtoOrderResult
import com.faire.proto.data.TaxDetail
import com.faire.proto.iso3166.ISO3166Alpha3
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit.USD

data class SeededBrandCart(
    val brandToken: Token<BRAND>,
    val cartItemTokens: List<Token<CART_ITEM>>,
)

@Singleton
internal class CalculatedOrderStub @Inject constructor(
    private val internalOrderCalculatorServiceApi: FakeInternalOrderCalculatorServiceApi,
) {
    fun stubCalculatedOrder(
        retailerToken: Token<RETAILER>,
        brandCart: SeededBrandCart,
        brandOrder: CalculatedBrandOrderFixture =
            CalculatedBrandOrderFixture(subtotal = moneyOf(250_00L, USD)),
        cartItemTokens: List<Token<CART_ITEM>> = brandCart.cartItemTokens,
        dutiesTaxesFees: ProtoDutiesTaxesFees? = ProtoDutiesTaxesFees(),
        destinationCountry: ISO3166Alpha3? = null,
        cartDisclaimers: CartDisclaimerResult? = null,
        checkoutSummary: ProtoCheckoutSummaryResult? = null,
        individualOrders: List<CalculatedOrder>? = null,
        freeDutiesReason: BrandOrder.FreeDutiesReason? = null,
        taxItems: List<CalculatedTaxItem> = listOf(),
    ) {
        val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = retailerToken,
            displayCurrency = USD,
            brands = mapOf(
                brandCart.brandToken to brandOrder.copy(
                    taxItems = taxItems.ifEmpty { brandOrder.taxItems },
                    freeDutiesReason = freeDutiesReason ?: brandOrder.freeDutiesReason,
                ),
            ),
        )
        stubProtoOrderResult(
            calculatedOrder = calculatedOrder,
            cartItemTokens = cartItemTokens,
            individualOrders = individualOrders ?: listOf(calculatedOrder),
            dutiesTaxesFees = dutiesTaxesFees,
            destinationCountry = destinationCountry,
            cartDisclaimers = cartDisclaimers,
            checkoutSummary = checkoutSummary,
        )
    }

    fun stubCalculatedOrder(
        retailerToken: Token<RETAILER>,
        brandOrders: Map<SeededBrandCart, CalculatedBrandOrderFixture>,
        cartItemTokens: List<Token<CART_ITEM>> = brandOrders.keys.flatMap { it.cartItemTokens },
        dutiesTaxesFees: ProtoDutiesTaxesFees? = ProtoDutiesTaxesFees(),
        destinationCountry: ISO3166Alpha3? = null,
        cartDisclaimers: CartDisclaimerResult? = null,
        checkoutSummary: ProtoCheckoutSummaryResult? = null,
    ) {
        val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = retailerToken,
            displayCurrency = USD,
            brands = brandOrders.entries.associate { (brandCart, fixture) -> brandCart.brandToken to fixture },
        )
        val individualOrders = calculatedOrder.brandOrdersGroups.map { (brandToken, group) ->
            calculatedOrder.copy(brandOrdersGroups = mapOf(brandToken to group))
        }
        stubProtoOrderResult(
            calculatedOrder = calculatedOrder,
            cartItemTokens = cartItemTokens,
            individualOrders = individualOrders,
            dutiesTaxesFees = dutiesTaxesFees,
            destinationCountry = destinationCountry,
            cartDisclaimers = cartDisclaimers,
            checkoutSummary = checkoutSummary,
        )
    }

    fun stubEmptyCalculatedOrder(
        retailerToken: Token<RETAILER>,
        cartItemTokens: List<Token<CART_ITEM>> = listOf(),
        dutiesTaxesFees: ProtoDutiesTaxesFees? = ProtoDutiesTaxesFees(),
        destinationCountry: ISO3166Alpha3? = null,
        cartDisclaimers: CartDisclaimerResult? = null,
        checkoutSummary: ProtoCheckoutSummaryResult? = null,
    ) {
        val calculatedOrder = CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = retailerToken,
            displayCurrency = USD,
            brands = mapOf(),
        )
        stubProtoOrderResult(
            calculatedOrder = calculatedOrder,
            cartItemTokens = cartItemTokens,
            individualOrders = listOf(),
            dutiesTaxesFees = dutiesTaxesFees,
            destinationCountry = destinationCountry,
            cartDisclaimers = cartDisclaimers,
            checkoutSummary = checkoutSummary,
        )
    }

    fun estimatedDutiesTaxesFees(
        brandToken: Token<BRAND>,
        taxDetails: List<TaxDetail>,
        upfrontDtfBrandTokens: List<Token<BRAND>> = listOf(),
    ): ProtoDutiesTaxesFees {
        return ProtoDutiesTaxesFees(
            estimatedByBrandToken = mapOf(
                brandToken.id to ProtoEstimatedBrandTaxDetails(taxDetails = taxDetails),
            ),
            upfrontDtfBrandTokens = upfrontDtfBrandTokens.map { it.id },
        )
    }

    fun checkoutSummaryResult(
        orderSignature: String? = "sig",
        isCheckoutBlocked: Boolean = false,
        lightweightShippingDisclaimerType: LightweightShippingDisclaimerType? =
            LightweightShippingDisclaimerType.NO_DISCLAIMER,
    ): ProtoCheckoutSummaryResult {
        return ProtoCheckoutSummaryResult(
            checkoutSignatures = ProtoCheckoutSignatures(orderSignature = orderSignature),
            checkoutInstrument = ProtoCheckoutInstrumentData(),
            blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(
                isCheckoutBlocked = isCheckoutBlocked,
            ),
            checkoutShippingAndBanner = ProtoCheckoutShippingAndBanner(
                lightweightShippingDisclaimerType = lightweightShippingDisclaimerType,
            ),
            checkoutUpsellDecision = ProtoCheckoutUpsellDecision(suppressInsiderMessage = false),
        )
    }

    private fun stubProtoOrderResult(
        calculatedOrder: CalculatedOrder,
        cartItemTokens: List<Token<CART_ITEM>>,
        individualOrders: List<CalculatedOrder>,
        dutiesTaxesFees: ProtoDutiesTaxesFees?,
        destinationCountry: ISO3166Alpha3?,
        cartDisclaimers: CartDisclaimerResult?,
        checkoutSummary: ProtoCheckoutSummaryResult?,
    ) {
        internalOrderCalculatorServiceApi.setResponse(cartItemTokens) {
            ProtoOrderResult(
                mainOrder = calculatedOrder.toProto(),
                individualOrders = individualOrders.map { it.toProto() },
                dutiesTaxesFees = dutiesTaxesFees,
                destinationCountry = destinationCountry,
                cartDisclaimers = cartDisclaimers,
                checkoutSummary = checkoutSummary,
            )
        }
    }
}
