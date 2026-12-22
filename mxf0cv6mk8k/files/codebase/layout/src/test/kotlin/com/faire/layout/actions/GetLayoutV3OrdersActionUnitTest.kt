package com.faire.layout.actions

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.orders.OrdersPageLayoutFetcher
import com.faire.proto.data.ViewLayout
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDERS_VIEW_LAYOUT_API_ENABLED_260821
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FETCHER_VIEW_LAYOUT_ID = "orders-fetcher-layout"

@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class GetLayoutV3OrdersActionUnitTest {
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val ordersPageLayoutFetcher = mockk<OrdersPageLayoutFetcher>()
    private val settings = mockk<Settings>()
    private val retailerSessionData = mockk<RetailerSessionData>()
    private val retailerToken = Token.generate<RETAILER>()

    private lateinit var action: GetLayoutV3OrdersAction

    @BeforeEach
    fun setUp() {
        action = GetLayoutV3OrdersAction(
            sessionDataProvider = sessionDataProvider,
            ordersPageLayoutFetcher = ordersPageLayoutFetcher,
            settings = settings,
        )
        every { sessionDataProvider.get() } returns retailerSessionData
        every { retailerSessionData.retailerToken } returns retailerToken
        every { settings.get(ORDERS_VIEW_LAYOUT_API_ENABLED_260821) } returns true
    }

    @Test
    fun `returns empty view layout without calling fetcher when kill switch is disabled`() {
        every { settings.get(ORDERS_VIEW_LAYOUT_API_ENABLED_260821) } returns false
        var fetchCount = 0
        every { ordersPageLayoutFetcher.getViewLayout(any()) } answers {
            fetchCount++
            ViewLayout()
        }

        val viewLayout = action.getOrdersViewLayout()

        assertThat(viewLayout).isEqualTo(ViewLayout())
        assertThat(fetchCount).isEqualTo(0)
    }

    @Test
    fun `invokes fetcher when kill switch is enabled`() {
        val fetcherViewLayout = ViewLayout(id = FETCHER_VIEW_LAYOUT_ID)
        var fetchCount = 0
        every { ordersPageLayoutFetcher.getViewLayout(retailerToken) } answers {
            fetchCount++
            fetcherViewLayout
        }

        val viewLayout = action.getOrdersViewLayout()

        assertThat(viewLayout).isSameAs(fetcherViewLayout)
        assertThat(fetchCount).isEqualTo(1)
    }
}
