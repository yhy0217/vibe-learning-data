package com.faire.layout.orders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.useragent.UserAgent
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenFulfillmentOrderTrackingDetailModal
import com.faire.proto.data.OpenModalAction.OpenOrderTrackingDetailModal
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val BRAND_ORDER_TOKEN = "bo_tracking"
private const val ORDER_TOKEN = "o_tracking"
private const val BRAND_TOKEN = "b_tracking"
private const val FULFILLMENT_ORDER_TOKEN = "fo_tracking"
private const val FAIRE_SOURCE_ORDER_DETAILS_LINK = "/orders/$ORDER_TOKEN/source"
private const val BRAND_ORDER_DETAILS_LINK = "/orders/$ORDER_TOKEN/$BRAND_TOKEN?brandOrderToken=$BRAND_ORDER_TOKEN"

private const val IPHONE_SAFARI_USER_AGENT =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
        "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
private const val ANDROID_CHROME_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_CHROME_USER_AGENT =
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class OrdersPageOrderTrackingClickActionResolverTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `desktop returns OpenOrderTrackingDetailModal`() {
        val actions = OrdersPageOrderTrackingClickActionResolver.resolveBrandOrder(
            brandOrderToken = BRAND_ORDER_TOKEN,
            mobileLink = BRAND_ORDER_DETAILS_LINK,
            isMobileAppOrMobileWeb = false,
        )

        assertThat(actions).containsExactly(
            Action(
                openModal = OpenModalAction(
                    openOrderTrackingDetailModal = OpenOrderTrackingDetailModal(
                        brandOrderToken = BRAND_ORDER_TOKEN,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `desktop fulfillment order opens the fulfillment order modal`() {
        val actions = OrdersPageOrderTrackingClickActionResolver.resolveFulfillmentOrder(
            fulfillmentOrderToken = FULFILLMENT_ORDER_TOKEN,
            orderToken = ORDER_TOKEN,
            mobileLink = FAIRE_SOURCE_ORDER_DETAILS_LINK,
            isMobileAppOrMobileWeb = false,
        )

        assertThat(actions).containsExactly(
            Action(
                openModal = OpenModalAction(
                    openFulfillmentOrderTrackingDetailModal = OpenFulfillmentOrderTrackingDetailModal(
                        fulfillmentOrderToken = FULFILLMENT_ORDER_TOKEN,
                        orderToken = ORDER_TOKEN,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `mobile fulfillment order navigates to its Faire Source link`() {
        val actions = OrdersPageOrderTrackingClickActionResolver.resolveFulfillmentOrder(
            fulfillmentOrderToken = FULFILLMENT_ORDER_TOKEN,
            orderToken = ORDER_TOKEN,
            mobileLink = FAIRE_SOURCE_ORDER_DETAILS_LINK,
            isMobileAppOrMobileWeb = true,
        )

        assertThat(actions).containsExactly(Action(navigate = NavigateAction(link = FAIRE_SOURCE_ORDER_DETAILS_LINK)))
    }

    @Test
    fun `native mobile brand order navigates to its mobile link`() {
        val actions = OrdersPageOrderTrackingClickActionResolver.resolveBrandOrder(
            brandOrderToken = BRAND_ORDER_TOKEN,
            mobileLink = BRAND_ORDER_DETAILS_LINK,
            isMobileAppOrMobileWeb = true,
        )

        assertThat(actions).containsExactly(
            Action(
                navigate = NavigateAction(link = BRAND_ORDER_DETAILS_LINK),
            ),
        )
    }

    @Test
    fun `isMobileAppOrMobileWeb is true for native mobile app`() {
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns true
            every { userAgent } returns UserAgent.from(DESKTOP_CHROME_USER_AGENT)
        }

        assertThat(
            OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(requestInformation),
        ).isTrue()
    }

    @Test
    fun `isMobileAppOrMobileWeb is true for iPhone mobile web`() {
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns false
            every { userAgent } returns UserAgent.from(IPHONE_SAFARI_USER_AGENT)
        }

        assertThat(
            OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(requestInformation),
        ).isTrue()
    }

    @Test
    fun `isMobileAppOrMobileWeb is true for Android mobile web`() {
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns false
            every { userAgent } returns UserAgent.from(ANDROID_CHROME_USER_AGENT)
        }

        assertThat(
            OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(requestInformation),
        ).isTrue()
    }

    @Test
    fun `isMobileAppOrMobileWeb is false for desktop web`() {
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns false
            every { userAgent } returns UserAgent.from(DESKTOP_CHROME_USER_AGENT)
        }

        assertThat(
            OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(requestInformation),
        ).isFalse()
    }

    @Test
    fun `isMobileAppOrMobileWeb is false when request information is null`() {
        assertThat(
            OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(null),
        ).isFalse()
    }

    @Test
    fun `iPhone mobile web brand order navigates to its mobile link`() {
        val requestInformation = mockk<RequestInformation> {
            every { isMobileApp } returns false
            every { userAgent } returns UserAgent.from(IPHONE_SAFARI_USER_AGENT)
        }

        val actions = OrdersPageOrderTrackingClickActionResolver.resolveBrandOrder(
            brandOrderToken = BRAND_ORDER_TOKEN,
            mobileLink = BRAND_ORDER_DETAILS_LINK,
            isMobileAppOrMobileWeb = OrdersPageOrderTrackingClickActionResolver.isMobileAppOrMobileWeb(
                requestInformation,
            ),
        )

        assertThat(actions).containsExactly(
            Action(
                navigate = NavigateAction(link = BRAND_ORDER_DETAILS_LINK),
            ),
        )
    }
}
