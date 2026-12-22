package com.faire.layout.retailer_assistant

import com.faire.common.DateTimeRange
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.localization.DateFormatter
import com.faire.product_detail_page.producers.ProductDeliveryWindowResolver
import com.faire.product_detail_page.producers.ProductLeadTimeBoundsResolver.EffectiveLeadTime
import com.faire.proto.data.Address
import com.faire.proto.data.DayMonthYear
import com.faire.proto.data.DayMonthYearPeriod
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.types.ShippingTimeEstimate
import com.faire.shipments.ShippingTimeRangeEstimator
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val NOW = DateTime(2026, 8, 7, 12, 0, DateTimeZone.UTC)
private val PRODUCT_LEAD_TIME =
    EffectiveLeadTime(lowerBoundLeadTimeDays = 3L, upperBoundLeadTimeDays = 8L, leadTimeDays = null)

@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantDeliveryEstimatorTest {
    private val shippingTimeRangeEstimator = mockk<ShippingTimeRangeEstimator>()
    private val clock = mockk<Clock>()

    private val estimator = RetailerAssistantDeliveryEstimator(
        shippingTimeRangeEstimator = shippingTimeRangeEstimator,
        productDeliveryWindowResolver = ProductDeliveryWindowResolver(
            shippingTimeRangeEstimator = shippingTimeRangeEstimator,
            clock = clock,
            dateFormatter = mockk<DateFormatter>(),
        ),
    )

    private val shipsTo = ShippingCostAddressData.fromAddress(Address(postalCode = "10001", country = "USA"))
    private val context = RetailerAssistantDeliveryContext(
        retailerToken = Token.generate<RETAILER>(),
        shipsTo = shipsTo,
        shipsFromByAddressToken = mapOf(),
    )

    @BeforeEach
    fun setUp() {
        every { clock.currentDateTime() } returns NOW
        every {
            shippingTimeRangeEstimator.getDeliveryWindowInDateTime(
                lowerBoundLeadTimeDays = any(),
                upperBoundLeadTimeDays = any(),
                leadTimeDays = any(),
                shipsFrom = null,
                shipsTo = shipsTo,
                retailerToken = context.retailerToken,
                date = null,
            )
        } answers {
            val lowerBound = firstArg<Long?>() ?: thirdArg<Long?>()!!
            val upperBound = secondArg<Long?>() ?: thirdArg<Long?>()!!
            DateTimeRange(NOW.plusDays(lowerBound.toInt()), NOW.plusDays(upperBound.toInt()))
        }
    }

    @Test
    fun `carries the delivery window as calendar dates when no preorder is active`() {
        val product = LayoutProduct(preorderable = false)

        val estimate = estimator.estimateProduct(
            product = product,
            orderabilityCounts = null,
            brand = LayoutBrand(),
            leadTime = PRODUCT_LEAD_TIME,
            hidesPreorders = false,
            context = context,
        )

        assertThat(estimate.estimatedGetByDateRange).isEqualTo(period(day(2026, 8, 10), day(2026, 8, 15)))
        assertThat(estimator.preorderShipWindow(product, orderabilityCounts = null, hidesPreorders = false)).isNull()
    }

    @Test
    fun `carries an active preorder's ship window and leaves the delivery window unset`() {
        val product = LayoutProduct(
            preorderable = true,
            expectedShipDate = DateTime(2026, 9, 1, 0, 0, DateTimeZone.UTC).millis,
            expectedShipWindowDays = 14L,
        )

        val estimate = estimator.estimateProduct(
            product = product,
            orderabilityCounts = null,
            brand = LayoutBrand(),
            leadTime = PRODUCT_LEAD_TIME,
            hidesPreorders = false,
            context = context,
        )

        assertThat(estimate.estimatedGetByDateRange).isNull()
        assertThat(estimator.preorderShipWindow(product, orderabilityCounts = null, hidesPreorders = false))
            .isEqualTo(period(day(2026, 9, 1), day(2026, 9, 15)))
    }

    @Test
    fun `treats a preorder hidden from the caller as a regular listing`() {
        val product = LayoutProduct(
            preorderable = true,
            expectedShipDate = DateTime(2026, 9, 1, 0, 0, DateTimeZone.UTC).millis,
            expectedShipWindowDays = 14L,
        )

        val estimate = estimator.estimateProduct(
            product = product,
            orderabilityCounts = null,
            brand = LayoutBrand(),
            leadTime = PRODUCT_LEAD_TIME,
            hidesPreorders = true,
            context = context,
        )

        assertThat(estimate.estimatedGetByDateRange).isEqualTo(period(day(2026, 8, 10), day(2026, 8, 15)))
        assertThat(estimator.preorderShipWindow(product, orderabilityCounts = null, hidesPreorders = true)).isNull()
    }

    @Test
    fun `estimates a brand's delivery window from its own lead time`() {
        every {
            shippingTimeRangeEstimator.getShippingTimeRangeEstimate(
                address1 = null,
                address2 = shipsTo,
                retailerToken = context.retailerToken,
            )
        } returns ShippingTimeEstimate(lowerBoundDays = 2, upperBoundDays = 5)

        val estimate = estimator.estimateBrand(LayoutBrand(leadTimeDays = 4L), context)

        assertThat(estimate.estimatedGetByDateRange).isEqualTo(period(day(2026, 8, 11), day(2026, 8, 11)))
        assertThat(estimate.shippingTimeDaysRange?.lowerBound).isEqualTo(2L)
        assertThat(estimate.shippingTimeDaysRange?.upperBound).isEqualTo(5L)
    }

    private fun period(start: DayMonthYear, end: DayMonthYear): DayMonthYearPeriod {
        return DayMonthYearPeriod(startDayAt = start, endDayAt = end)
    }

    private fun day(year: Int, month: Int, day: Int): DayMonthYear {
        return DayMonthYear(day = day, month = month, year = year)
    }
}
