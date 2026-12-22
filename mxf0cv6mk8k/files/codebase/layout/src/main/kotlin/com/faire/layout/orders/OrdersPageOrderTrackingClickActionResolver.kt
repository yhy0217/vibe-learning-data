package com.faire.layout.orders

import com.faire.core.session.RequestInformation
import com.faire.proto.data.Action
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.OpenModalAction
import com.faire.proto.data.OpenModalAction.OpenFulfillmentOrderTrackingDetailModal
import com.faire.proto.data.OpenModalAction.OpenOrderTrackingDetailModal

internal object OrdersPageOrderTrackingClickActionResolver {
    fun resolveBrandOrder(
        brandOrderToken: String,
        mobileLink: String,
        isMobileAppOrMobileWeb: Boolean,
    ): List<Action> = if (isMobileAppOrMobileWeb) {
        listOf(Action(navigate = NavigateAction(link = mobileLink)))
    } else {
        listOf(
            Action(
                openModal = OpenModalAction(
                    openOrderTrackingDetailModal = OpenOrderTrackingDetailModal(
                        brandOrderToken = brandOrderToken,
                    ),
                ),
            ),
        )
    }

    fun resolveFulfillmentOrder(
        fulfillmentOrderToken: String,
        orderToken: String,
        mobileLink: String,
        isMobileAppOrMobileWeb: Boolean,
    ): List<Action> = if (isMobileAppOrMobileWeb) {
        listOf(Action(navigate = NavigateAction(link = mobileLink)))
    } else {
        listOf(
            Action(
                openModal = OpenModalAction(
                    openFulfillmentOrderTrackingDetailModal = OpenFulfillmentOrderTrackingDetailModal(
                        fulfillmentOrderToken = fulfillmentOrderToken,
                        orderToken = orderToken,
                    ),
                ),
            ),
        )
    }

    fun isMobileAppOrMobileWeb(requestInformation: RequestInformation?): Boolean =
        requestInformation?.isMobileApp == true ||
            requestInformation?.userAgent?.getMobileOperatingSystemIfExists() != null
}
