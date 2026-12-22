package com.faire.carts.validators

import com.faire.carts.CartItemGroupKey
import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet

/**
 * Validates that every row backing a single open-sizing item ends up with a consistent `savedForLater`. Mixed
 * state makes the merged tile total disagree with the cart total (which excludes saved options); see FD-350894.
 * Computes the resulting state per option and rejects only a genuine mix; pure quantity/removal changes and
 * carts already mixed before this check are left alone.
 */
internal object OpenSizingSavedForLaterValidator {
    data class ExistingOpenSizingRow(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val savedForLater: Boolean,
    )

    data class SavedForLaterViolation(
        val cartItemGroupKey: CartItemGroupKey,
        val resultingSavedForLaterValues: Set<Boolean>,
    )

    fun findViolations(
        openSizingRequestItemsByGroupKey: Map<CartItemGroupKey, List<UpdateRequestCartItem>>,
        existingRowsByGroupKey: Map<CartItemGroupKey, List<ExistingOpenSizingRow>>,
        inheritedSavedForLaterItems: Set<UpdateRequestCartItem> = setOf(),
    ): List<SavedForLaterViolation> {
        return openSizingRequestItemsByGroupKey.mapNotNull { (groupKey, requestItems) ->
            val existingRows = existingRowsByGroupKey[groupKey].orEmpty()
            val existingOptionTokens = existingRows.mapToSet { it.productOptionToken }

            // Don't trap carts that were already mixed before this check existed; a backfill repairs those.
            if (existingRows.mapToSet { it.savedForLater }.size > 1) {
                return@mapNotNull null
            }

            val touchesSavedForLater = requestItems.any { it.savedForLater != null }
            val addsNewPositiveQuantityRow = requestItems.any {
                it.quantity > 0 && it.productOptionToken !in existingOptionTokens
            }
            // Pure quantity/tester changes or removals on existing rows can't introduce a mix.
            if (!touchesSavedForLater && !addsNewPositiveQuantityRow) {
                return@mapNotNull null
            }

            val resultingSavedForLaterByOption = mutableMapOf<Token<PRODUCT_OPTION>, Boolean>()
            for (existingRow in existingRows) {
                resultingSavedForLaterByOption[existingRow.productOptionToken] = existingRow.savedForLater
            }
            for (requestItem in requestItems) {
                if (requestItem.quantity == 0L) {
                    // Removal: the delete path forces savedForLater = false and drops the row from the item.
                    resultingSavedForLaterByOption.remove(requestItem.productOptionToken)
                } else {
                    // A null savedForLater keeps an existing row's value; new rows take their group's inherited value.
                    val currentValue = resultingSavedForLaterByOption[requestItem.productOptionToken]
                    resultingSavedForLaterByOption[requestItem.productOptionToken] =
                        requestItem.savedForLater ?: currentValue ?: (requestItem in inheritedSavedForLaterItems)
                }
            }

            val resultingValues = resultingSavedForLaterByOption.values.toSet()
            if (resultingValues.size > 1) {
                SavedForLaterViolation(cartItemGroupKey = groupKey, resultingSavedForLaterValues = resultingValues)
            } else {
                null
            }
        }
    }
}
