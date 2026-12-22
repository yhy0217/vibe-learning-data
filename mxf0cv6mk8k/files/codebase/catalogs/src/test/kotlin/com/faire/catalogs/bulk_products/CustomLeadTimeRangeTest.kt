package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.CustomLeadTimeBounds
import com.faire.catalogs.bulk_products.service.CustomLeadTimeRange
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class CustomLeadTimeRangeTest {
    @Test
    fun `every preset maps back onto itself from its own bounds`() {
        for (range in CustomLeadTimeRange.entries) {
            val bounds = CustomLeadTimeBounds(
                lowerBoundDays = range.lowerBoundDays.toLong(),
                upperBoundDays = range.upperBoundDays.toLong(),
            )

            assertThat(CustomLeadTimeRange.fromBounds(bounds)).isEqualTo(range)
        }
    }

    @Test
    fun `an override inside a preset but with different bounds maps onto nothing`() {
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 2, upperBoundDays = 5)))
            .isNull()
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 5, upperBoundDays = 20)))
            .isNull()
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 89, upperBoundDays = 95)))
            .isNull()
    }

    @Test
    fun `an override missing one of a preset's bounds maps onto nothing`() {
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = null, upperBoundDays = 10)))
            .isNull()
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 4, upperBoundDays = null)))
            .isNull()
    }

    @Test
    fun `ninety plus maps from the frontend 90-120 bounds`() {
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 90, upperBoundDays = 120)))
            .isEqualTo(CustomLeadTimeRange.NINETY_PLUS_DAYS)
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 90, upperBoundDays = null)))
            .isNull()
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 365, upperBoundDays = null)))
            .isNull()
    }

    @Test
    fun `bounds outside every preset map onto nothing`() {
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = null, upperBoundDays = null)))
            .isNull()
        assertThat(CustomLeadTimeRange.fromBounds(CustomLeadTimeBounds(lowerBoundDays = 0, upperBoundDays = 0)))
            .isNull()
    }

    @Test
    fun `bounded presets map both bounds to the lead time config`() {
        with(CustomLeadTimeRange.SIXTY_ONE_TO_NINETY_DAYS.toLeadTimeConfig()) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(61L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(90L)
        }
    }

    @Test
    fun `open-ended preset writes the frontend 90-120 bounds`() {
        with(CustomLeadTimeRange.NINETY_PLUS_DAYS.toLeadTimeConfig()) {
            assertThat(lowerBoundLeadTimeDays).isEqualTo(90L)
            assertThat(upperBoundLeadTimeDays).isEqualTo(120L)
        }
    }
}
