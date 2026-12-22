package com.faire.catalogs.products.sale_state.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.sumQuantity

internal object ProductOpenSizingInventoryUtils {

    fun partitionProductOptionsByInventory(
        optionData: List<OptionOpenSizingPartitionData>,
        perStyleMinOrderQuantity: InventoryQuantity.Quantity,
    ): ProductOptionsByInventory {
        val optionsInStock = mutableListOf<OptionOpenSizingPartitionData>()
        val optionsOutOfStock = mutableListOf<OptionOpenSizingPartitionData>()

        val optionsByStyle = optionData.groupBy { it.styleName }
        for ((_, options) in optionsByStyle) {
            val optionsByInsufficientInventory = options.partition { optionData ->
                // We check that the value is tracked /and/ there is none available
                val availableQuantity = optionData.availableQuantity
                availableQuantity is InventoryQuantity.Quantity && !availableQuantity.isAvailable
            }

            val optionsExplicitlyOutOfStock = optionsByInsufficientInventory.first
            val optionsNotExplicitlyOutOfStock = optionsByInsufficientInventory.second
            val totalInventory = optionsNotExplicitlyOutOfStock.asSequence()
                .map { it.availableQuantity }
                // Default to perStyleMinOrderQuantity so that a single option which does not having
                // inventory tracked can still satisfy totalInventory >= perStyleMinOrderQuantity. The other
                // reasonable default would be 0, but that would require at least one option with inventory
                // tracking, and for it to have enough inventory
                .sumQuantity { perStyleMinOrderQuantity }

            if (totalInventory < perStyleMinOrderQuantity) {
                optionsOutOfStock.addAll(optionsNotExplicitlyOutOfStock)
            } else {
                optionsInStock.addAll(optionsNotExplicitlyOutOfStock)
            }

            optionsOutOfStock.addAll(optionsExplicitlyOutOfStock)
        }

        return ProductOptionsByInventory(optionsInStock.map { it.token }, optionsOutOfStock.map { it.token })
    }

    data class ProductOptionsByInventory(
        val optionsInStock: List<Token<PRODUCT_OPTION>>,
        val optionsOutOfStock: List<Token<PRODUCT_OPTION>>,
    )

    data class OptionOpenSizingPartitionData(
        val token: Token<PRODUCT_OPTION>,
        val styleName: String?,
        val availableQuantity: InventoryQuantity,
    ) {
        companion object {
            fun fromDbCatalogProductOption(
                session: ReadSession,
                dbCatalogProductOption: DbCatalogProductOption,
                availableQuantity: InventoryQuantity,
            ): OptionOpenSizingPartitionData = OptionOpenSizingPartitionData(
                token = dbCatalogProductOption.token,
                styleName = dbCatalogProductOption.getStyleName(),
                availableQuantity = availableQuantity,
            )
        }
    }
}
