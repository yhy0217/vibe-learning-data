package com.faire.carts.v2

import com.faire.carts.UpdateRequestCartItem
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class DraftOrderCartUpdateChecker @Inject constructor(
    private val dataLoader: DataLoader,
) {
    fun shouldUpdateDraftOrderCart(
        cartToken: Token<CART>,
        updatingCartItems: List<UpdateRequestCartItem>,
        requestShipDate: Long?,
    ): Boolean {
        val requestedShipDate = dataLoader.getCartRequestedShipDate(cartToken)
        if (requestedShipDate != requestShipDate) {
            return true
        }

        if (updatingCartItems.isEmpty()) {
            return false
        }

        val cartItems = dataLoader.getCartItems(cartToken)
        if (updatingCartItems.size != cartItems.size) {
            return true
        }

        val existingItemsByCustomizationKey = cartItems.associateBy { it.uniqueCustomizationKey }
        for (updatingCartItem in updatingCartItems) {
            val itemToken = updatingCartItem.getCartItemKey()
            val dbCartItem = if (updatingCartItem.customizations.any { it.token == null }) {
                return true
            } else {
                existingItemsByCustomizationKey[itemToken]
            }
            if (
                dbCartItem == null ||
                updatingCartItem.quantity != dbCartItem.quantity ||
                updatingCartItem.includesTester != null && updatingCartItem.includesTester != dbCartItem.includesTester
            ) {
                return true
            }

            val existingCustomizations = dataLoader.getItemCustomizations(
                updatingCartItem.customizations.map { it.token!!.toToken() },
            )

            for (customization in updatingCartItem.customizations) {
                val existingCustomization = existingCustomizations.getValue(customization.token!!.toToken())
                if (existingCustomization.type != customization.type || existingCustomization.value != customization.value_) {
                    return true
                }
            }
        }

        return false
    }

    interface DataLoader {
        fun getCartRequestedShipDate(cartToken: Token<CART>): Long?
        fun getCartItems(cartToken: Token<CART>): List<UpdateCheckerCartItem>
        fun getItemCustomizations(
            tokens: Collection<Token<ITEM_CUSTOMIZATION>>,
        ): Map<Token<ITEM_CUSTOMIZATION>, UpdateCheckerItemCustomization>
    }
}

internal data class UpdateCheckerCartItem(
    val uniqueCustomizationKey: String,
    val quantity: Long,
    val includesTester: Boolean,
)

internal data class UpdateCheckerItemCustomization(
    val type: CustomizationType,
    val value: String,
)
