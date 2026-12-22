package com.faire.shipments

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.protos.combine
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.ShippingCostEstimator.ProductOptionShippingInfo
import com.faire.shipments.producers.CartShipmentFreeShippingEstimateWindowResolver
import com.faire.shipments.producers.CartShipmentFreeShippingEstimateWindowResolver.CartShipmentFreeShippingEstimateItem
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class CartShipmentFreeShippingEstimateWindowResolverTest {
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()

    @Test
    fun `same start different ends use one combined-window estimate key when enabled`() {
        val start = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC)
        val shortWindow = ShippingWindow(start, 15)
        val longWindow = ShippingWindow(start, 29)
        val combinedWindow = listOf(shortWindow, longWindow).combine()

        val resolved = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = setOf(brandToken),
            items = listOf(
                estimateItem(shortWindow, isActivePreorderShipment = true),
                estimateItem(longWindow, isActivePreorderShipment = true),
            ),
        )

        assertThat(estimateKeys(resolved)).containsExactly(
            BrandAndShippingWindow(brandToken, combinedWindow),
        )
        assertThat(resolved).hasSize(2)
    }

    @Test
    fun `same start different ends keep per-item windows when no brand combines windows`() {
        val start = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC)
        val shortWindow = ShippingWindow(start, 15)
        val longWindow = ShippingWindow(start, 29)

        val resolved = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = setOf(),
            items = listOf(
                estimateItem(shortWindow, isActivePreorderShipment = true),
                estimateItem(longWindow, isActivePreorderShipment = true),
            ),
        )

        assertThat(estimateKeys(resolved)).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, shortWindow),
            BrandAndShippingWindow(brandToken, longWindow),
        )
    }

    @Test
    fun `brands without combined shipment windows keep per-item windows when enabled`() {
        val start = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC)
        val shortWindow = ShippingWindow(start, 15)
        val longWindow = ShippingWindow(start, 29)

        val resolved = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = setOf(otherBrandToken),
            items = listOf(
                estimateItem(shortWindow, isActivePreorderShipment = true),
                estimateItem(longWindow, isActivePreorderShipment = true),
            ),
        )

        assertThat(estimateKeys(resolved)).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, shortWindow),
            BrandAndShippingWindow(brandToken, longWindow),
        )
    }

    @Test
    fun `different starts keep separate estimate keys when enabled`() {
        val earlierWindow = ShippingWindow(DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC), 29)
        val laterWindow = ShippingWindow(DateTime(2026, 11, 16, 0, 0, DateTimeZone.UTC), 15)

        val resolved = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = setOf(brandToken),
            items = listOf(
                estimateItem(earlierWindow, isActivePreorderShipment = true),
                estimateItem(laterWindow, isActivePreorderShipment = true),
            ),
        )

        assertThat(estimateKeys(resolved)).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, earlierWindow),
            BrandAndShippingWindow(brandToken, laterWindow),
        )
    }

    @Test
    fun `in-stock items stay separate from preorders that share a start date when enabled`() {
        val start = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC)
        val preorderWindow = ShippingWindow(start, 15)
        val requestedShipWindow = ShippingWindow(start, 0)

        val resolved = CartShipmentFreeShippingEstimateWindowResolver.resolve(
            brandsWithCombinedShipmentWindows = setOf(brandToken),
            items = listOf(
                estimateItem(preorderWindow, isActivePreorderShipment = true),
                estimateItem(requestedShipWindow, isActivePreorderShipment = false),
            ),
        )

        assertThat(estimateKeys(resolved)).containsExactlyInAnyOrder(
            BrandAndShippingWindow(brandToken, preorderWindow),
            BrandAndShippingWindow(brandToken, requestedShipWindow),
        )
    }

    @Test
    fun `without combined windows an item keeps its window until it ends`() {
        val now = DateTime(2026, 11, 10, 0, 0, DateTimeZone.UTC)
        val futureShipDate = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC).millis
        val startedShipDate = DateTime(2026, 11, 1, 0, 0, DateTimeZone.UTC).millis
        val endedShipDate = DateTime(2026, 10, 1, 0, 0, DateTimeZone.UTC).millis

        fun isActive(expectedShipDate: Long, expectedShipWindowDays: Long?): Boolean =
            CartShipmentFreeShippingEstimateWindowResolver.isActivePreorderShipment(
                useCombinedShipmentWindows = false,
                expectedShipDate = expectedShipDate,
                expectedShipWindowDays = expectedShipWindowDays,
                preordered = false,
                now = now,
            )

        assertThat(isActive(futureShipDate, expectedShipWindowDays = 14)).isTrue()
        assertThat(isActive(startedShipDate, expectedShipWindowDays = 14)).isTrue()
        assertThat(isActive(startedShipDate, expectedShipWindowDays = null)).isFalse()
        assertThat(isActive(endedShipDate, expectedShipWindowDays = 14)).isFalse()
    }

    @Test
    fun `toggle on uses CartItem preordered and window end`() {
        val now = DateTime(2026, 11, 10, 0, 0, DateTimeZone.UTC)
        val startedShipDate = DateTime(2026, 11, 1, 0, 0, DateTimeZone.UTC).millis
        val futureShipDate = DateTime(2026, 11, 15, 0, 0, DateTimeZone.UTC).millis

        assertThat(
            CartShipmentFreeShippingEstimateWindowResolver.isActivePreorderShipment(
                useCombinedShipmentWindows = true,
                expectedShipDate = startedShipDate,
                expectedShipWindowDays = 29,
                preordered = true,
                now = now,
            ),
        ).isTrue()
        assertThat(
            CartShipmentFreeShippingEstimateWindowResolver.isActivePreorderShipment(
                useCombinedShipmentWindows = true,
                expectedShipDate = futureShipDate,
                expectedShipWindowDays = 14,
                preordered = false,
                now = now,
            ),
        ).isFalse()
        assertThat(
            CartShipmentFreeShippingEstimateWindowResolver.isActivePreorderShipment(
                useCombinedShipmentWindows = true,
                expectedShipDate = startedShipDate,
                expectedShipWindowDays = 5,
                preordered = true,
                now = now,
            ),
        ).isFalse()
    }

    private fun estimateKeys(
        items: List<ProductOptionShippingInfo>,
    ): Set<BrandAndShippingWindow> {
        return items.mapToSet { BrandAndShippingWindow(it.brandToken, it.shippingWindow) }
    }

    private fun estimateItem(
        shippingWindow: ShippingWindow?,
        isActivePreorderShipment: Boolean,
    ): CartShipmentFreeShippingEstimateItem {
        return CartShipmentFreeShippingEstimateItem(
            productOptionShippingInfo = ProductOptionShippingInfo(
                brandToken = brandToken,
                productToken = Token.generate<PRODUCT>(),
                productOptionToken = Token.generate<PRODUCT_OPTION>(),
                productOptionWholesalePrice = moneyOf(20_00L, USD),
                productOptionWholesalePriceRetailerCurrency = moneyOf(20_00L, USD),
                productOptionQuantity = 1L,
                productOptionBrandShipsFromCountry = Country.USA,
                taxonomyTypeToken = null,
                isProductPreorderable = isActivePreorderShipment,
                shippingWindow = shippingWindow,
            ),
            isActivePreorderShipment = isActivePreorderShipment,
        )
    }
}
