package com.faire.carts.v2

import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.inalytics.client.AsyncClientEventLogger
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.data.TypedClientEventModel
import com.faire.proto.data.TypedClientEventRequest
import com.faire.proto.logging.Surface
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartShipmentUpdateEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CART_SHIPMENT_UPDATE_EVENT_KEY = "cart-cart_shipment_update-action_category_edit"

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartShipmentUpdateEventsLogger @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val asyncClientEventLogger: AsyncClientEventLogger,
) {
    fun logCartShipmentUpdateEvents(
        updateResult: UpdateCartResultAndLoggingData,
        response: UpdateCartResponseV2,
        featuredShipmentKeysByBrand: Map<Token<BRAND>, Set<BrandCartShipmentKey>>,
    ) {
        val requestInfo = actionScopedRequestInformation.getIfInScope()
        if (requestInfo?.isSyntheticRequest == true) return

        val appPlatform = runCatching {
            requestInfo?.appOS?.let { AppPlatform.valueOf(it.uppercase()) }
        }.getOrNull()
        val appVersion = requestInfo?.appVersion

        val events = updateResult.brandData.flatMap { brandData ->
            val featuredGroup = response.updatedBrandData
                .firstOrNull { it.brandToken == brandData.brandToken.id }
                ?.updatedShipmentGroup
                ?: return@flatMap listOf()
            val featuredShipmentKeys = featuredShipmentKeysByBrand[brandData.brandToken].orEmpty()

            if (brandData.editedShipmentKeys.any { it in featuredShipmentKeys }) {
                listOf(
                    CartShipmentUpdateEvent(
                        brandToken = brandData.brandToken.id,
                        cartToken = response.token,
                        shipmentGroupIdentifier = featuredGroup.identifier,
                        isPreorder = featuredGroup.isPreorder,
                        expectedShipDate = featuredGroup.expectedShipDate,
                        isMinimumMet = featuredGroup.amountBelowMinimum?.amountCents?.let { it <= 0 },
                    ),
                )
            } else {
                brandData.editedShipmentKeys.map { key ->
                    CartShipmentUpdateEvent(
                        brandToken = brandData.brandToken.id,
                        cartToken = response.token,
                        shipmentGroupIdentifier = key.identifier(brandData.brandCartToken),
                        isPreorder = key.isPreorder,
                        isMinimumMet = false,
                    )
                }
            }
        }
        if (events.isEmpty()) return

        val eventRequests = events.map { event ->
            TypedClientEventRequest(
                eventKey = CART_SHIPMENT_UPDATE_EVENT_KEY,
                clientCreatedAt = clock.currentTimeMillis(),
                appPlatform = appPlatform,
                appVersion = appVersion,
                surface = Surface.CART,
                eventModel = TypedClientEventModel(cartShipmentUpdateEvent = event),
            )
        }
        asyncClientEventLogger.logClientEvents(eventRequests, logger)
    }
}
