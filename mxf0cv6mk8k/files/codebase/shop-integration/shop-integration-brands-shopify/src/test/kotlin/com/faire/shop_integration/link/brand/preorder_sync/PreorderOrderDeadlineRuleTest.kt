package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.UNPUBLISH_AT_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.PreorderOrderDeadline.UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START
import com.faire.shop_integration.link.brand.preorder_sync.date.DateInterval
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

private val SHIP_WINDOW = DateInterval(start = LocalDate.of(2027, 3, 1), end = LocalDate.of(2027, 3, 31))

@TagProductArea(ProductArea.PREORDERS)
internal class PreorderOrderDeadlineRuleTest {
    @Test
    fun `gives no order deadline when the rule has none`() {
        assertThat(PreorderOrderDeadlineRule.NO_DEADLINE.orderDeadlineFor(SHIP_WINDOW)).isNull()
    }

    @Test
    fun `puts the order deadline the configured days before the window start`() {
        assertThat(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 7).orderDeadlineFor(SHIP_WINDOW))
            .isEqualTo(LocalDate.of(2027, 2, 22))
    }

    @Test
    fun `puts the order deadline on the window start when the rule is zero days`() {
        assertThat(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 0).orderDeadlineFor(SHIP_WINDOW))
            .isEqualTo(SHIP_WINDOW.start)
    }

    @Test
    fun `reads each order deadline choice from the settings`() {
        assertThat(PreorderOrderDeadlineRule.from(AVAILABLE_TO_SHIP_AT_SHIP_WINDOW_START, null))
            .isEqualTo(PreorderOrderDeadlineRule.NO_DEADLINE)
        assertThat(PreorderOrderDeadlineRule.from(UNPUBLISH_AT_SHIP_WINDOW_START, null))
            .isEqualTo(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 0))
        assertThat(PreorderOrderDeadlineRule.from(UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START, 10))
            .isEqualTo(PreorderOrderDeadlineRule(daysBeforeShipWindowStart = 10))
    }

    @Test
    fun `is not configured without a choice or without the days before the window start`() {
        assertThat(PreorderOrderDeadlineRule.from(orderDeadline = null, orderDeadlineDaysBeforeShipWindow = null))
            .isNull()
        assertThat(PreorderOrderDeadlineRule.from(UNPUBLISH_DAYS_BEFORE_SHIP_WINDOW_START, null)).isNull()
    }
}
