package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductOption.OrderabilityType
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.FaireOptionPreorderDates
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

@TagProductArea(ProductArea.PREORDERS)
internal class FaireOptionPreorderDatesReaderTest {
    @Test
    fun `reads the ship window and order deadline of a preorder`() {
        val option = InternalProductOption(
            orderabilityType = OrderabilityType.PREORDER,
            expectedShipDate = Instant.parse("2027-03-01T12:59:59Z").toEpochMilli(),
            expectedShipWindowDays = 14L,
            stopSellingAt = Instant.parse("2027-02-22T12:59:59Z").toEpochMilli(),
        )

        assertThat(FaireOptionPreorderDatesReader.read(option)).isEqualTo(
            FaireOptionPreorderDates(
                shipWindow = DateInterval(
                    start = LocalDate.of(2027, 3, 1),
                    end = LocalDate.of(2027, 3, 15),
                ),
                orderDeadline = LocalDate.of(2027, 2, 22),
            ),
        )
    }

    @Test
    fun `reads a single-day ship window when the window days are missing`() {
        val option = InternalProductOption(
            orderabilityType = OrderabilityType.PREORDER,
            expectedShipDate = Instant.parse("2027-03-01T12:59:59Z").toEpochMilli(),
        )

        assertThat(FaireOptionPreorderDatesReader.read(option)?.shipWindow)
            .isEqualTo(DateInterval.ofDay(LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun `reads a preorder with no ship date as a preorder with no window`() {
        val option = InternalProductOption(orderabilityType = OrderabilityType.PREORDER)

        assertThat(FaireOptionPreorderDatesReader.read(option))
            .isEqualTo(FaireOptionPreorderDates(shipWindow = null, orderDeadline = null))
    }

    @Test
    fun `reads no preorder dates for an option that is not a preorder`() {
        val option = InternalProductOption(
            orderabilityType = OrderabilityType.IMMEDIATE,
            expectedShipDate = Instant.parse("2027-03-01T12:59:59Z").toEpochMilli(),
        )

        assertThat(FaireOptionPreorderDatesReader.read(option)).isNull()
    }
}
