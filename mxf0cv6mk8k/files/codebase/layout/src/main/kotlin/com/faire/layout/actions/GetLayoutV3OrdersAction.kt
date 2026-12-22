package com.faire.layout.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.layout.orders.OrdersPageLayoutFetcher
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.data.UserRole
import com.faire.proto.data.ViewLayout
import com.faire.settings.CoreOrdersAndReviewsSetting.ORDERS_VIEW_LAYOUT_API_ENABLED_260821
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes

@Singleton
@OpenForTesting
@TagProductArea(ProductArea.RETAILER_ORDER_MANAGEMENT)
internal class GetLayoutV3OrdersAction @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val ordersPageLayoutFetcher: OrdersPageLayoutFetcher,
    private val settings: Settings,
) : WebAction {
    @Get("/api/v3/layout/orders/view-layout")
    @ResponseContentType(MediaTypes.APPLICATION_JSON, MediaTypes.APPLICATION_PROTOBUF)
    @UserSession(allowedRoles = [UserRole.RETAILER])
    @EndpointPriority(Priority.NORMAL)
    @MonitorLatency
    fun getOrdersViewLayout(): ViewLayout {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?: throw unauthorized()

        if (!settings.get(ORDERS_VIEW_LAYOUT_API_ENABLED_260821)) {
            return ViewLayout()
        }

        return ordersPageLayoutFetcher.getViewLayout(retailerSessionData.retailerToken)
    }
}
