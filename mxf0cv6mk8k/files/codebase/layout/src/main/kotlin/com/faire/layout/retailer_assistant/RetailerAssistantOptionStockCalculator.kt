package com.faire.layout.retailer_assistant

import com.faire.core.protos.isPreorder
import com.faire.core.protos.isPurchasable
import com.faire.proto.data.ProductOption

internal object RetailerAssistantOptionStockCalculator {
    fun isInStock(option: ProductOption, allowSalesWhenOutOfStock: Boolean): Boolean {
        val availableUnits = option.availableUnits
        val hasUnits = availableUnits == null ||
            availableUnits > 0 ||
            option.isPreorder() ||
            allowSalesWhenOutOfStock
        return option.isPurchasable(allowSalesWhenOutOfStock) && hasUnits
    }

    fun count(options: List<ProductOption>, allowSalesWhenOutOfStock: Boolean): OptionCounts {
        val inStockOptions = options.filter { isInStock(it, allowSalesWhenOutOfStock) }
        return OptionCounts(
            optionCount = options.size.toLong(),
            inStockOptionCount = inStockOptions.size.toLong(),
            preorderableOptionCount = inStockOptions
                .count { it.isPreorder() }
                .toLong(),
        )
    }

    data class OptionCounts(
        val optionCount: Long,
        val inStockOptionCount: Long,
        val preorderableOptionCount: Long,
    )
}
