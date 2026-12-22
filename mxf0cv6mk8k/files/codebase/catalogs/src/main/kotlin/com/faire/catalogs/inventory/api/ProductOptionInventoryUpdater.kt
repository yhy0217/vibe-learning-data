package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import org.joda.time.DateTime

/**
 * Service for updating product option states after inventory changes.
 * This is separate from inventory updates themselves to avoid circular dependencies.
 */
interface ProductOptionInventoryUpdater {
    fun updateProductOptions(
        session: WriteSession,
        updates: Collection<ProductOptionUpdate>,
    )

    data class ProductOptionUpdate(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val state: Product.LifecycleState?,
        val backorderedUntilDate: DateTime?,
    )
}
