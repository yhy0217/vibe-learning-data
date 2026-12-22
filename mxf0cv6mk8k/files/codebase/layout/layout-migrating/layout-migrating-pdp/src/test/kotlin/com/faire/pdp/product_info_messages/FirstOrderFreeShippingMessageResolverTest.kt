package com.faire.pdp.product_info_messages

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.pdp.product_info_messages.FirstOrderFreeShippingMessageResolver.shouldShowFirstOrderFreeShippingMessage
import com.faire.proto.data.FreeShippingReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class FirstOrderFreeShippingMessageResolverTest {
    @Test
    fun `shows the message for an identified retailer on web with a first order free shipping reason`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(FreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
            ),
        ).isTrue()
    }

    @Test
    fun `does not show the message when there is no retailer`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = false,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(FreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
            ),
        ).isFalse()
    }

    @Test
    fun `does not show the message on the mobile app`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = true,
                validatedFreeShippingReasons = listOf(FreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
            ),
        ).isFalse()
    }

    @Test
    fun `does not show the message when no free shipping reasons were validated`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(),
            ),
        ).isFalse()
    }

    @Test
    fun `does not show the message for other free shipping reasons`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(
                    FreeShippingReason.FIRST_APP_ORDER_FREE_SHIPPING,
                    FreeShippingReason.EMPLOYEE_GRANTED_FREE_SHIPPING,
                ),
            ),
        ).isFalse()
    }

    @Test
    fun `shows the message when first order free shipping is one of several reasons`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(
                    FreeShippingReason.EMPLOYEE_GRANTED_FREE_SHIPPING,
                    FreeShippingReason.FIRST_ORDER_FREE_SHIPPING,
                ),
            ),
        ).isTrue()
    }

    @Test
    fun `does not show the message when validated reasons are unset`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = true,
                isMobileApp = false,
                validatedFreeShippingReasons = listOf(null),
            ),
        ).isFalse()
    }

    @Test
    fun `does not show the message on the mobile app even when there is no retailer`() {
        assertThat(
            shouldShowFirstOrderFreeShippingMessage(
                hasRetailer = false,
                isMobileApp = true,
                validatedFreeShippingReasons = listOf(FreeShippingReason.FIRST_ORDER_FREE_SHIPPING),
            ),
        ).isFalse()
    }
}
