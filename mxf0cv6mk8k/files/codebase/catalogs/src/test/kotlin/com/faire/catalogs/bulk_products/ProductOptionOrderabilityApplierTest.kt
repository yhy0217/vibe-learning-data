package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ProductOptionOrderabilityApplier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.Days
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ProductOptionOrderabilityApplierTest {
    @Test
    fun `preorder with keep active past order by date leaves stop selling at null`() {
        val shipByStart = DateTime(2016, 1, 3, 12, 59, 59, 0)
        val shipByEnd = DateTime(2016, 1, 10, 12, 59, 59, 0)

        val updated = ProductOptionOrderabilityApplier.applyOrderability(
            productOption = ProductOption(),
            preorderable = true,
            shipByStartDate = shipByStart,
            shipByEndDate = shipByEnd,
            orderByDate = DateTime(2016, 1, 2, 12, 59, 59, 0),
            keepActivePastOrderByDate = true,
        )

        with(updated) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(shipByStart.millis)
            assertThat(expectedShipWindowDays!!.toInt()).isEqualTo(Days.daysBetween(shipByStart, shipByEnd).days)
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `preorder with order by date sets stop selling at to the order by date`() {
        val shipByStart = DateTime(2016, 8, 3, 12, 59, 59, 0)
        val shipByEnd = DateTime(2016, 10, 10, 12, 59, 59, 0)
        val orderByDate = DateTime(2016, 2, 2, 12, 59, 59, 0)

        val updated = ProductOptionOrderabilityApplier.applyOrderability(
            productOption = ProductOption(),
            preorderable = true,
            shipByStartDate = shipByStart,
            shipByEndDate = shipByEnd,
            orderByDate = orderByDate,
            keepActivePastOrderByDate = null,
        )

        with(updated) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(shipByStart.millis)
            assertThat(expectedShipWindowDays!!.toInt()).isEqualTo(Days.daysBetween(shipByStart, shipByEnd).days)
            assertThat(stopSellingAt).isEqualTo(orderByDate.millis)
        }
    }

    @Test
    fun `preorder without order by date sets stop selling at to expected ship date`() {
        val shipByStart = DateTime(2016, 1, 3, 12, 59, 59, 0)
        val shipByEnd = DateTime(2016, 1, 10, 12, 59, 59, 0)

        val updated = ProductOptionOrderabilityApplier.applyOrderability(
            productOption = ProductOption(),
            preorderable = true,
            shipByStartDate = shipByStart,
            shipByEndDate = shipByEnd,
            orderByDate = null,
            keepActivePastOrderByDate = null,
        )

        with(updated) {
            assertThat(orderabilityType).isEqualTo(PREORDER)
            assertThat(expectedShipDate).isEqualTo(shipByStart.millis)
            assertThat(stopSellingAt).isEqualTo(expectedShipDate)
        }
    }

    @Test
    fun `blank dates unset preorder`() {
        val updated = ProductOptionOrderabilityApplier.applyOrderability(
            productOption = ProductOption(
                orderabilityType = PREORDER,
                expectedShipDate = DateTime(2016, 1, 3, 12, 59, 59, 0).millis,
                expectedShipWindowDays = 7L,
                stopSellingAt = DateTime(2016, 1, 2, 12, 59, 59, 0).millis,
            ),
            preorderable = false,
            shipByStartDate = null,
            shipByEndDate = null,
            orderByDate = null,
            keepActivePastOrderByDate = null,
        )

        with(updated) {
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }

    @Test
    fun `immediate option leaves ship dates unset`() {
        val updated = ProductOptionOrderabilityApplier.applyOrderability(
            productOption = ProductOption(),
            preorderable = false,
            shipByStartDate = null,
            shipByEndDate = null,
            orderByDate = null,
            keepActivePastOrderByDate = null,
        )

        with(updated) {
            assertThat(orderabilityType).isEqualTo(IMMEDIATE)
            assertThat(expectedShipDate).isNull()
            assertThat(expectedShipWindowDays).isNull()
            assertThat(stopSellingAt).isNull()
        }
    }
}
