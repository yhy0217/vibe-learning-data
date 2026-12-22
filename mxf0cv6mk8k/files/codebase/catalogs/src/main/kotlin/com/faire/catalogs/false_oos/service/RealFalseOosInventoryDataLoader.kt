package com.faire.catalogs.false_oos.service

import com.faire.catalogs.inventory.api.CombinedInventoryQuantityReader
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantity
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reads [FalseOosInventoryQuantities] from the catalogs database, summing on hand and committed across all of
 * each option's inventory locations.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RealFalseOosInventoryDataLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val combinedInventoryQuantityReader: CombinedInventoryQuantityReader,
) : FalseOosInventoryDataLoader {
    override fun loadInventoryByProductOptionToken(
        productOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, FalseOosInventoryQuantities> {
        if (productOptionTokens.isEmpty()) return mapOf()
        return transactor.callReplicaReadOnly { session ->
            val dbOptions = ProductOptionQueries.findByTokens(session, productOptionTokens)
            val quantitiesByOption = combinedInventoryQuantityReader.getCombinedQuantitiesInSession(
                session = session,
                productOptionTokens = dbOptions.mapTo(mutableSetOf()) { it.token },
            )
            dbOptions.associate { dbOption ->
                val optionQuantities = quantitiesByOption[dbOption.token]
                val onHandProto = (optionQuantities?.onHand ?: InventoryQuantity.Untracked).toProto()
                val committedProto = (optionQuantities?.committed ?: InventoryQuantity.Quantity.Zero).toProto()
                dbOption.token to FalseOosInventoryQuantities(
                    onHandInventory = onHandProto,
                    committedInventory = committedProto,
                    imageUrl = dbOption.getBestImageToDisplay()?.url,
                    minOrderQuantity = dbOption.product?.orderability?.minOrderQuantity?.quantity,
                    unitMultiplier = dbOption.product?.orderability?.unitMultiplier,
                )
            }
        }
    }
}
