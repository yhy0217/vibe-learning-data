package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.maybeGetInventoryKey
import com.faire.proto.data.ProductOption

/**
 * Live available units, read once per request for every candidate. Like the product page, an option keeps the
 * available units it already carries.
 */
internal class RetailerAssistantAvailableUnits(
    private val quantitiesByKey: Map<OptionInventoryKey, InventoryQuantity>,
) {
    private val quantitiesByProductToken by lazy {
        quantitiesByKey.entries
            .groupBy({ it.key.productToken }, { it.key.optionToken to it.value })
            .mapValues { (_, quantities) -> quantities.toMap() }
    }

    fun forProduct(productToken: Token<PRODUCT>): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        return quantitiesByProductToken[productToken].orEmpty()
    }

    fun fill(options: List<ProductOption>): List<ProductOption> {
        return options.map(::fill)
    }

    private fun fill(option: ProductOption): ProductOption {
        if (option.availableUnits != null) {
            return option
        }
        val quantity = option.maybeGetInventoryKey()?.let { quantitiesByKey[it] } ?: return option
        return option.copy(availableUnits = quantity.asNullableLong)
    }
}
