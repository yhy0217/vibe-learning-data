package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.issues.CartItemIssueTranslationKeys
import com.faire.carts.producers.CartsProducersBatchSizes.CART_ITEMS_BATCH_SIZE
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.CAN_SUBSCRIBE_ON_TILE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.SUBSCRIBED
import com.faire.localization.StringTranslator
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBED_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBE_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType.ITEM_REMOVED
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Renders [CartItemUpdate]s for the cart items flagged by the availability composite. Kept separate
 * from detection so the detector can be consumed by producers that compute back-in-stock eligibility
 * (needed here for the CTA) without creating a dependency cycle.
 */
@Singleton
internal class UnavailableCartItemUpdatesProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
) : Producer {

    @Produces
    fun produces(
        @Batched(CART_ITEMS_BATCH_SIZE) cartItems: List<CartItemV2>,
        unavailableCartItemReasons: Map<Token<CART_ITEM>, UnavailableReason>,
        backInStockNotificationStatusByProductToken: Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus>,
    ): Map<Token<CART_ITEM>, CartItemUpdate> {
        if (unavailableCartItemReasons.isEmpty()) return mapOf()

        return cartItems
            .asSequence()
            .mapNotNull { cartItem ->
                val cartItemToken = cartItem.token?.toToken<CART_ITEM>() ?: return@mapNotNull null
                val reason = unavailableCartItemReasons[cartItemToken] ?: return@mapNotNull null
                if (reason != UnavailableReason.OUT_OF_STOCK) return@mapNotNull null

                val productToken = cartItem.productToken!!.toToken<PRODUCT>()
                val cta = when (backInStockNotificationStatusByProductToken[productToken]) {
                    SUBSCRIBED -> SUBSCRIBED_TO_NOTIFICATIONS
                    CAN_SUBSCRIBE_ON_TILE -> SUBSCRIBE_TO_NOTIFICATIONS
                    INELIGIBLE, null -> null
                }

                cartItemToken to CartItemUpdate(
                    message = stringTranslator.get(
                        CartItemIssueTranslationKeys.getTranslationKey(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK),
                    ),
                    reason = CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK,
                    cta = cta,
                    resolutionType = ITEM_REMOVED,
                )
            }
            .toMap()
    }
}
