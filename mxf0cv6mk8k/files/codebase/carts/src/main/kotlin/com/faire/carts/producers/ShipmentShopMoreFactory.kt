package com.faire.carts.producers

import com.faire.carts.v2.BrandCartShipment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.UrlFactory
import com.faire.common.getRelative
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.proto.data.CartItem
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.CART_SHIPMENT_SHOP_MORE
import com.faire.search.filters.SearchFilterQueryParams
import com.faire.search.filters.ShipDateFilterKeys
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal data class ShipmentShopMore(
    val label: String,
    val url: String,
)

@Singleton
internal class ShipmentShopMoreFactory @Inject constructor(
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val preorderShipDateResolver: PreorderShipDateResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun create(brandToken: Token<BRAND>, shipment: BrandCartShipment, items: List<CartItem>): ShipmentShopMore? {
        val filterKeys = shipDateFilterKeys(shipment, items).ifEmpty { return null }
        return ShipmentShopMore(
            label = shopMoreLabel(shipment, items, filterKeys),
            url = brandPageUrl(
                brandToken,
                SearchFilterQueryParams.of(filterKeys, CART_SHIPMENT_SHOP_MORE) + ("refCart" to "1"),
            ),
        )
    }

    /**
     * The brand page filtered to [shipment]'s ship dates, for the back-in-stock alert's card, or null when the
     * shipment has no ship date to filter on.
     *
     * Unlike [create]'s link it carries no referrer: the alert's links carry no attribution, and the cart's
     * shop-more referrer would count alert clicks as clicks on the cart page.
     */
    fun alertBrandPageUrl(brandToken: Token<BRAND>, shipment: BrandCartShipment, items: List<CartItem>): String? {
        val filterKeys = shipDateFilterKeys(shipment, items).ifEmpty { return null }
        return brandPageUrl(brandToken, SearchFilterQueryParams.of(filterKeys))
    }

    private fun shipDateFilterKeys(shipment: BrandCartShipment, items: List<CartItem>): List<String> {
        if (!shipment.isPreorder) {
            val mergedPreorderShipDates = items
                .filter { it.token!!.toToken<CART_ITEM>() in shipment.mergedPreorderCartItemTokens }
                .mapNotNull { it.expectedShipDate }
            return listOf(ShipDateFilterKeys.SHIP_DATE_NOW_KEY) + dateFilterKeys(mergedPreorderShipDates)
        }
        return dateFilterKeys(shipDateMillis(shipment, items))
    }

    private fun dateFilterKeys(shipDateMillis: List<Long>): List<String> {
        return shipDateMillis.map(::utcShipDate).toSortedSet().map(ShipDateFilterKeys::forDate)
    }

    private fun shopMoreLabel(shipment: BrandCartShipment, items: List<CartItem>, filterKeys: List<String>): String {
        if (filterKeys.size > 1) {
            return stringTranslator.get("cart.shipment_group.shop_more_consolidated")
        }
        if (!shipment.isPreorder) {
            return stringTranslator.get("cart.shipment_group.shop_more_asap")
        }
        val shipStart = shipment.shippingWindow?.start ?: shipDateMillis(shipment, items).min().toDateTime()
        return stringTranslator.get(
            "cart.shipment_group.shop_more",
            mapOf("date" to dateFormatter.format(preorderShipDateResolver.displayDate(shipStart), FaireDateFormat.SHORT_DATE)),
        )
    }

    private fun shipDateMillis(shipment: BrandCartShipment, items: List<CartItem>): List<Long> {
        return items.mapNotNull { it.expectedShipDate }.ifEmpty { listOfNotNull(shipment.shippingWindow?.start?.millis) }
    }

    private fun utcShipDate(epochMillis: Long): LocalDate = LocalDate.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC)

    private fun brandPageUrl(brandToken: Token<BRAND>, params: Map<String, String>): String {
        val urlBuilder = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).brandPage(brandToken).newBuilder()
        for ((name, value) in params) {
            urlBuilder.addQueryParameter(name, value)
        }
        return urlBuilder.build().getRelative()
    }
}
