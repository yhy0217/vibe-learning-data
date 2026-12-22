package com.faire.carts.v2

import com.faire.carts.CartSetting.ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.inalytics.client.AsyncClientEventLogger
import com.faire.proto.data.TypedClientEventModel
import com.faire.proto.data.TypedClientEventRequest
import com.faire.proto.logging.Surface
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartItemCheckoutEvent
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CART_ITEM_CHECKOUT_EVENT_KEY = "cart-cart_item_checkout_event-action_category_unknown"

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartCheckoutEventsLogger @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val asyncClientEventLogger: AsyncClientEventLogger,
    private val settings: Settings,
) {
    fun logCartCheckoutEvent(result: CheckoutCartResultAndLoggingData) {
        if (!settings.get(ENABLE_CART_ITEM_CHECKOUT_EVENT_LOGGING_261117)) return
        if (result.checkedOutCartLoggingData.isEmpty()) return
        val requestInfo = actionScopedRequestInformation.getIfInScope()
        if (requestInfo?.isSyntheticRequest == true) return

        val appPlatform = runCatching {
            requestInfo?.appOS?.let { AppPlatform.valueOf(it.uppercase()) }
        }.getOrNull()
        val appVersion = requestInfo?.appVersion

        val eventRequests = result.checkedOutCartLoggingData.map { checkedOutCartItem ->
            TypedClientEventRequest(
                eventKey = CART_ITEM_CHECKOUT_EVENT_KEY,
                clientCreatedAt = clock.currentTimeMillis(),
                appPlatform = appPlatform,
                appVersion = appVersion,
                surface = Surface.SURFACE_UNKNOWN,
                eventModel = TypedClientEventModel(
                    cartItemCheckoutEvent = CartItemCheckoutEvent(
                        retailerToken = checkedOutCartItem.retailerToken?.id,
                        productToken = checkedOutCartItem.productToken.id,
                        cartItemToken = checkedOutCartItem.cartItemToken.id,
                        checkedOutAt = checkedOutCartItem.checkedOutAt,
                    ),
                ),
            )
        }

        asyncClientEventLogger.logClientEvents(eventRequests, logger)
    }
}
