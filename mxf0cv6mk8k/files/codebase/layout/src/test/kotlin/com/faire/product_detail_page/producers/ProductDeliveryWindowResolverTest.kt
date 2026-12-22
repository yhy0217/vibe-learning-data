package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.product_detail_page.LayoutProductToProductConverter.toProductProto
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.data.Address
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

private const val RENDERED_ESTIMATE = "Est. delivery Mar 3 - Mar 10"
private const val FORMATTED_WINDOW = "Apr 1 - Apr 8"
private val NOW = DateTime(2026, 8, 7, 0, 0, 0)
private val LEAD_TIME = EffectiveLeadTime(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 8L, leadTimeDays = 5L)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductDeliveryWindowResolverTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()
    private val clock = mockk<Clock>()
    private val dateFormatter = mockk<DateFormatter>()

    private val resolver = ProductDeliveryWindowResolver(
        shippingTimeRangeEstimator = shippingTimeRangeEstimator,
        clock = clock,
        dateFormatter = dateFormatter,
    )

    private val retailerToken = Token.generate<RETAILER>()
    private val shipsFrom = ShippingCostAddressData.fromAddress(Address(postalCode = "94103", country = "USA"))
    private val shipsTo = ShippingCostAddressData.fromAddress(Address(postalCode = "10001", country = "USA"))

    @BeforeEach
    fun setUp() {
        every { clock.currentDateTime() } returns NOW
    }

    @Test
    fun `returns the rendered carrier estimate when no preorder is active`() {
        every {
            shippingTimeRangeEstimator.renderedShippingDeliveryTimeEstimate(
                lowerBoundLeadTimeDays = LEAD_TIME.lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = LEAD_TIME.upperBoundLeadTimeDays,
                leadTimeDays = LEAD_TIME.leadTimeDays,
                shipsFrom = shipsFrom,
                shipsTo = shipsTo,
                retailerToken = retailerToken,
            )
        } returns RENDERED_ESTIMATE

        assertThat(resolve(Product())).isEqualTo(RENDERED_ESTIMATE)
    }

    @Test
    fun `returns the expected ship window for an active preorder`() {
        val product = activePreorder()
        val windowStart = DateTime(product.expectedShipDate!!, DateTimeZone.UTC)
        every { dateFormatter.formatDateRange(windowStart, windowStart.plusDays(7)) } returns FORMATTED_WINDOW

        assertThat(resolve(product)).isEqualTo(FORMATTED_WINDOW)
    }

    @Test
    fun `exposes the ship window only for an active preorder`() {
        val product = activePreorder()

        assertThat(resolver.activePreorderShipWindow(product, hidesPreorders = false))
            .isEqualTo(ShippingWindow(start = DateTime(product.expectedShipDate!!, DateTimeZone.UTC), durationDays = 7))
        assertThat(resolver.activePreorderShipWindow(product, hidesPreorders = true)).isNull()
        assertThat(resolver.activePreorderShipWindow(Product(), hidesPreorders = false)).isNull()
    }

    @ParameterizedTest(name = "hidesPreorders={0} mixedOrderability={1}")
    @CsvSource("false, false", "true, false", "false, true")
    fun `the layout product ship window matches the converted product`(
        hidesPreorders: Boolean,
        mixedOrderability: Boolean,
    ) {
        val product = LayoutProduct(
            preorderable = true,
            expectedShipDate = NOW.plusDays(10).millis,
            expectedShipWindowDays = 7L,
        )
        val orderabilityCounts = ProductOrderabilityCounts(
            preorderableOptionsCount = 1L,
            immediatelyOrderableOptionsCount = if (mixedOrderability) 1L else 0L,
        )

        val window = resolver.activePreorderShipWindow(product, orderabilityCounts, hidesPreorders)

        assertThat(window).isEqualTo(
            resolver.activePreorderShipWindow(product.toProductProto(orderabilityCounts), hidesPreorders),
        )
        assertThat(window != null).isEqualTo(!hidesPreorders && !mixedOrderability)
    }

    private fun activePreorder(): Product {
        return Product(
            preorderable = true,
            expectedShipDate = NOW.plusDays(10).millis,
            expectedShipWindowDays = 7L,
        )
    }

    private fun resolve(product: Product): String? {
        return resolver.resolve(
            product = product,
            hidesPreorders = false,
            leadTime = LEAD_TIME,
            shipsFrom = shipsFrom,
            shipsTo = shipsTo,
            retailerToken = retailerToken,
        )
    }
}
