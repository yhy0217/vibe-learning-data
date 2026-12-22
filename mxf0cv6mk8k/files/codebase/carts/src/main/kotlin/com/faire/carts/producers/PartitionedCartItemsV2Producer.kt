package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.isSelected
import com.faire.carts.producers.qualifiers.WithCartItemUpdates
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.CartItemV2
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class PartitionedCartItemsV2(
    val active: Map<Token<CART_ITEM>, CartItemV2>,
    val savedForLater: Map<Token<CART_ITEM>, CartItemV2>,
    val removed: Map<Token<CART_ITEM>, CartItemV2>,
)

@Singleton
@TagProductArea(ProductArea.CART)
internal class PartitionedCartItemsV2Producer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @WithCartItemUpdates cartItemsV2: List<CartItemV2>,
        partition: CartItemPartition,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): PartitionedCartItemsV2 {
        val active = mutableMapOf<Token<CART_ITEM>, CartItemV2>()
        val savedForLater = mutableMapOf<Token<CART_ITEM>, CartItemV2>()
        val removed = mutableMapOf<Token<CART_ITEM>, CartItemV2>()

        for (item in cartItemsV2) {
            val representativeToken = item.token!!.toToken<CART_ITEM>()
            val bucket = classifyGroup(item, representativeToken, partition)
            when (bucket) {
                // Only filter active cart on `selected` state.
                // `selected` isn't displayed or updated in the UI on SFL or removed items.
                Bucket.ACTIVE -> {
                    if (validatedGetCartRequest.includeOnlySelectedItems && !item.isSelected()) continue
                    active[representativeToken] = item
                }
                Bucket.SAVED_FOR_LATER -> savedForLater[representativeToken] = item
                Bucket.REMOVED -> removed[representativeToken] = item.copy(badgeList = null)
            }
        }

        return PartitionedCartItemsV2(active = active, savedForLater = savedForLater, removed = removed)
    }

    private fun classifyGroup(
        item: CartItemV2,
        representativeToken: Token<CART_ITEM>,
        partition: CartItemPartition,
    ): Bucket {
        // For open-sizing groups, all sibling option tokens must be checked collectively:
        // the group is only removed if every option is removed, and only saved-for-later if
        // every option is saved-for-later. A single active option keeps the whole group active.
        if (item.type == CartItemV2.Type.OPEN_SIZING) {
            val allTokens = buildList {
                add(representativeToken)
                item.associatedCartItemTokens.mapTo(this) { it.toToken<CART_ITEM>() }
            }
            return when {
                allTokens.all { it in partition.removedTokens } -> Bucket.REMOVED
                allTokens.all { it in partition.savedForLaterTokens } -> Bucket.SAVED_FOR_LATER
                allTokens.any { it in partition.activeTokens } -> Bucket.ACTIVE
                // Mixed saved-for-later / removed group with no active options: treat as saved-for-later
                // so the group does not reappear in the active cart.
                else -> Bucket.SAVED_FOR_LATER
            }
        }

        return when (representativeToken) {
            in partition.removedTokens -> Bucket.REMOVED
            in partition.savedForLaterTokens -> Bucket.SAVED_FOR_LATER
            else -> Bucket.ACTIVE
        }
    }

    private enum class Bucket { ACTIVE, SAVED_FOR_LATER, REMOVED }
}
