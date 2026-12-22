package com.faire.carts.v2

import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.RequestInformation
import com.faire.core.time.Clock
import com.faire.inalytics.client.AsyncClientEventLogger
import com.faire.money.MoneyChangeException
import com.faire.money.MoneyChanger
import com.faire.money.convertCartItemTotalPrice
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TypedClientEventModel
import com.faire.proto.data.TypedClientEventRequest
import com.faire.proto.user_event_types.AppPlatform
import com.faire.proto.user_event_types.CartItemUpdateEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

private const val CART_CHANGE_EVENT_KEY = "product_tile-cart_update-action_category_edit"

private val logger = Logger.getLogger(ProductArea.CART)

@Singleton
internal class CartClientEventsLogger @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val clock: Clock,
    private val asyncClientEventLogger: AsyncClientEventLogger,
    private val moneyChanger: MoneyChanger,
) {
    fun logCartUpdateEvent(result: UpdateCartResultAndLoggingData) {
        if (actionScopedRequestInformation.getIfInScope()?.isSyntheticRequest == true) return

        // Typed events need to share the same surface and surface variant for a given API call
        val cartItemsPerSurface = result.cartItemsData.groupBy {
            Pair(it.loggingData.surface, it.loggingData.surfaceVariant)
        }

        val cartItemUpdateEventsPerSurface = cartItemsPerSurface.map { (surfaceAndVariant, cartItems) ->
            surfaceAndVariant to cartItems.map { updatedCartItem ->
                CartItemUpdateEvent(
                    cartItemToken = updatedCartItem.cartItemToken.id,
                    productToken = updatedCartItem.productToken.id,
                    productOptionToken = updatedCartItem.productOptionToken.id,
                    quantityInCart = updatedCartItem.quantityInCart,
                    productContainerDefinition = updatedCartItem.loggingData.productContainerDefinition,
                    surfaceViewId = updatedCartItem.loggingData.surfaceViewId,
                    dataFetchId = updatedCartItem.loggingData.dataFetchIds,
                    dataFetchCandidateId = updatedCartItem.loggingData.dataFetchCandidateId,
                    previousQuantityInCart = updatedCartItem.previousQuantityInCart,
                    savedForLater = updatedCartItem.savedForLater,
                    previousSavedForLater = updatedCartItem.previousSavedForLater,
                    itemTotalUsd = itemTotalUsd(updatedCartItem),
                )
            }
        }

        val requestInfo = actionScopedRequestInformation.getIfInScope()
        val appPlatform = runCatching {
            requestInfo?.appOS?.let { AppPlatform.valueOf(it.uppercase()) }
        }.getOrNull()
        val appVersion = requestInfo?.appVersion

        val eventRequests = cartItemUpdateEventsPerSurface.flatMap { (surfaceAndVariant, updateEvents) ->
            updateEvents.map { updateEvent ->
                TypedClientEventRequest(
                    eventKey = CART_CHANGE_EVENT_KEY,
                    clientCreatedAt = clock.currentTimeMillis(),
                    appPlatform = appPlatform,
                    appVersion = appVersion,
                    surface = surfaceAndVariant.first,
                    surfaceVariant = surfaceAndVariant.second,
                    eventModel = TypedClientEventModel(
                        cartItemUpdateEvent = updateEvent,
                    ),
                )
            }
        }

        asyncClientEventLogger.logClientEvents(eventRequests, logger)
    }

    private fun itemTotalUsd(updatedCartItem: UpdateCartResultAndLoggingData.UpdatedCartItemData): FaireMoney? {
        if (updatedCartItem.quantityInCart <= 0) return moneyOf(0L, CurrencyUnit.USD)
        return try {
            moneyChanger.convertCartItemTotalPrice(updatedCartItem.totalPrice, CurrencyUnit.USD)
        } catch (e: MoneyChangeException) {
            logger.warn(e, "Could not convert total price of cart item ${updatedCartItem.cartItemToken} to USD")
            null
        }
    }
}
