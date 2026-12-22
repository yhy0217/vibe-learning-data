package com.faire.catalogs.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION

data class LocationInventoryKey(
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>,
)
