package com.faire.catalogs.false_oos.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

/**
 * Loads what the false out-of-stock banner and review modal show for each product option: its on hand and
 * committed units, its display image, and its product's min order quantity and unit multiplier.
 */
internal interface FalseOosInventoryDataLoader {
    fun loadInventoryByProductOptionToken(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities>
}

internal data class FalseOosInventoryQuantities(
    val onHandInventory: ProtoInventoryQuantity,
    val committedInventory: ProtoInventoryQuantity,
    /** Best display image URL for the option, or null when neither the option nor its product has one. */
    val imageUrl: String? = null,
    /** Parent product's minimum order quantity (`DbCatalogProduct.orderability.minOrderQuantity`); null if unknown. */
    val minOrderQuantity: Long? = null,
    /** Parent product's unit multiplier (`DbCatalogProduct.orderability.unitMultiplier`); null if unknown. */
    val unitMultiplier: Long? = null,
)
