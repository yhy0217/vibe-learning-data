package com.faire.carts

import com.faire.common.DateTimeRange
import com.faire.common.DateTimes
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class ShipmentGroupTextFormatterTest {
    private val dateFormatter = mockk<DateFormatter>()
    private val stringTranslator = mockk<StringTranslator>()

    @Test
    fun `formatEstimatedGetByDateRange uses long label when simplified formatting is disabled`() {
        val range = DateTimeRange(DateTime.parse("2026-01-01"), DateTime.parse("2026-01-08"))
        every { dateFormatter.formatDateRangeWithoutYear(range.startDate, range.endDate) } returns "Jan 1-8"
        every { stringTranslator.get("cart.est_delivery", "Jan 1-8") } returns "Estimated delivery Jan 1-8"

        val result = ShipmentGroupTextFormatter.formatEstimatedGetByDateRange(
            range = range,
            useSimplifiedFormatting = false,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Estimated delivery Jan 1-8")
    }

    @Test
    fun `formatEstimatedGetByDateRange uses short mobile label when simplified formatting is enabled`() {
        val range = DateTimeRange(DateTime.parse("2026-01-01"), DateTime.parse("2026-01-08"))
        every { dateFormatter.formatDateRangeWithoutYear(range.startDate, range.endDate) } returns "Jan 1-8"
        every { stringTranslator.get("cart.est_delivery.short.mobile", "Jan 1-8") } returns "Est. delivery Jan 1-8"

        val result = ShipmentGroupTextFormatter.formatEstimatedGetByDateRange(
            range = range,
            useSimplifiedFormatting = true,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Est. delivery Jan 1-8")
    }

    @Test
    fun `formatTitle returns group name when simplified formatting is disabled`() {
        val result = ShipmentGroupTextFormatter.formatTitle(
            groupName = "Ships February 1, 2026",
            expectedShipDate = DateTime.parse("2026-02-01").millis,
            expectedShipWindowDays = null,
            requestedShipDate = null,
            isFaireSourceLeadTime = false,
            useSimplifiedFormatting = false,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Ships February 1, 2026")
    }

    @Test
    fun `formatTitle uses short ship date when simplified formatting is enabled`() {
        val shipDate = DateTime.parse("2026-02-01").millis
        every {
            dateFormatter.format(DateTimes.fromMillis(shipDate), FaireDateFormat.SHORT_DATE)
        } returns "Feb 1"
        every { stringTranslator.get("cart.ships", "Feb 1") } returns "Ships Feb 1"

        val result = ShipmentGroupTextFormatter.formatTitle(
            groupName = "Ships February 1, 2026",
            expectedShipDate = shipDate,
            expectedShipWindowDays = null,
            requestedShipDate = null,
            isFaireSourceLeadTime = false,
            useSimplifiedFormatting = true,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Ships Feb 1")
    }

    @Test
    fun `formatTitle uses requested ship date for immediate items when simplified formatting is enabled`() {
        val requestedShipDate = DateTime.parse("2026-05-01").millis
        every {
            dateFormatter.format(DateTimes.fromMillis(requestedShipDate), FaireDateFormat.SHORT_DATE)
        } returns "May 1"
        every { stringTranslator.get("cart.ships", "May 1") } returns "Ships May 1"

        val result = ShipmentGroupTextFormatter.formatTitle(
            groupName = "Ships May 1, 2026",
            expectedShipDate = null,
            expectedShipWindowDays = null,
            requestedShipDate = requestedShipDate,
            isFaireSourceLeadTime = false,
            useSimplifiedFormatting = true,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Ships May 1")
    }

    @Test
    fun `formatTitle keeps group name for Faire Source lead time`() {
        val result = ShipmentGroupTextFormatter.formatTitle(
            groupName = "Faire Source orders ship within 3 days.",
            expectedShipDate = null,
            expectedShipWindowDays = null,
            requestedShipDate = null,
            isFaireSourceLeadTime = true,
            useSimplifiedFormatting = true,
            dateFormatter = dateFormatter,
            stringTranslator = stringTranslator,
        )

        assertThat(result).isEqualTo("Faire Source orders ship within 3 days.")
    }
}
