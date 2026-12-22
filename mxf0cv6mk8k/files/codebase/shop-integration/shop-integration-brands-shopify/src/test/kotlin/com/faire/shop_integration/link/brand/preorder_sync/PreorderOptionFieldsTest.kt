package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.toId
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.shop_integration.link.brand.preorder_sync.date.BrandReviewReason
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import com.faire.shop_integration.link.brand.preorder_sync.date.ParsedPreorderDeadlineDate
import com.faire.shop_integration.link.brand.preorder_sync.date.ParsedPreorderShipWindow
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateResolution
import com.faire.shop_integration.link.brand.preorder_sync.date.PreorderDateSource
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val POS_PRODUCT_OPTION_ID = 1.toId<DbPosProductOption>()
private val SHIP_WINDOW = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 31))
private val ORDER_DEADLINE = LocalDate.of(2027, 2, 15)

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderOptionFieldsTest {
    @Test
    fun `a dated preorder gets its ship date, ship window and order deadline`() {
        val fields = PreorderOptionFields.fromPreorderDateResolution(
            PreorderDateResolution.Preorder(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                shipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    interval = SHIP_WINDOW,
                    textMatch = null,
                ),
                orderDeadline = ParsedPreorderDeadlineDate(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    date = ORDER_DEADLINE,
                    textMatch = null,
                ),
                skippedDates = listOf(),
            ),
        )

        assertThat(fields).isEqualTo(
            PreorderOptionFields(
                orderabilityType = PREORDER,
                expectedShipDate = PreorderDateFormatConverter.toEpochMillis(SHIP_WINDOW.start),
                expectedShipWindowDays = SHIP_WINDOW.days,
                stopSellingAt = PreorderDateFormatConverter.toEpochMillis(ORDER_DEADLINE),
            ),
        )
    }

    @Test
    fun `a dated preorder without an order deadline has no stop selling date`() {
        val fields = PreorderOptionFields.fromPreorderDateResolution(
            PreorderDateResolution.Preorder(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                shipWindow = ParsedPreorderShipWindow(
                    source = PreorderDateSource.PRODUCT_TAGS,
                    interval = SHIP_WINDOW,
                    textMatch = null,
                ),
                orderDeadline = null,
                skippedDates = listOf(),
            ),
        )

        assertThat(fields?.stopSellingAt).isNull()
    }

    @Test
    fun `a preorder needing brand review is a preorder without dates`() {
        val fields = PreorderOptionFields.fromPreorderDateResolution(
            PreorderDateResolution.NeedsBrandReview(
                posProductOptionId = POS_PRODUCT_OPTION_ID,
                reason = BrandReviewReason.NO_FUTURE_SHIP_WINDOW,
                skippedDates = listOf(),
            ),
        )

        assertThat(fields).isEqualTo(
            PreorderOptionFields(
                orderabilityType = PREORDER,
                expectedShipDate = null,
                expectedShipWindowDays = null,
                stopSellingAt = null,
            ),
        )
    }

    @Test
    fun `an option keeping its Faire preorder dates gets no preorder fields`() {
        val fields = PreorderOptionFields.fromPreorderDateResolution(
            PreorderDateResolution.KeepFairePreorderDates(POS_PRODUCT_OPTION_ID),
        )

        assertThat(fields).isNull()
    }
}
