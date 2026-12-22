package com.faire.carts.emulator

import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.proto.ShouldUpdateBrandInvoiceCartRequest
import com.faire.common.toToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShouldUpdateBrandInvoiceActionEmulator @Inject internal constructor() {
    fun shouldUpdate(cart: TestCart, request: ShouldUpdateBrandInvoiceCartRequest): Boolean {
        if (request.requestedShipDate != cart.brandCarts.single().requestedShipDate?.millis) {
            return true
        }

        val updatingCartItems = request.items.map { UpdateRequestCartItem.fromUpdateRequestCartItemProto(it) }

        if (updatingCartItems.isEmpty()) {
            return false
        }

        val cartItems = cart.brandCarts.flatMap { it.cartItems }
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

            val existingCustomizations = cartItems.flatMap { it.customizations }.associateBy { it.token }
            for (customization in updatingCartItem.customizations) {
                val existingCustomization = existingCustomizations.getValue(customization.token!!.toToken())
                if (existingCustomization.type != customization.type || existingCustomization.value != customization.value_) {
                    return true
                }
            }
        }

        return false
    }
}
