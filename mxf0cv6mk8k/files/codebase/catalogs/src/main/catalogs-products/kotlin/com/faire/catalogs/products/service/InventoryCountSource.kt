package com.faire.catalogs.products.service

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION

sealed interface InventoryCountSource {
    data object OptionLevel : InventoryCountSource

    data class BrandLocation(val inventoryLocationToken: Token<INVENTORY_LOCATION>) : InventoryCountSource

    data object NoLocation : InventoryCountSource
}
