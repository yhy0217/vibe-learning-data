// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.mapNotNullToSet
import com.faire.core.wire.WireMessageFilter
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Deprecated("This filter exists as a transition away from providing ProductOption.availableUnits")
@Singleton
internal class ProductOptionAvailableUnitsWireFilter @Inject constructor(
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
) : WireMessageFilter<ProductOption, ProductOptionAvailableUnitsWireFilter.WarmupResults> {
    override fun messageTypes(): Set<Class<out ProductOption>> = setOf(ProductOption::class.java)

    override fun batchWarmup(values: List<ProductOption>): WarmupResults {
        val options = values.filter { it.availableUnits == null } // Only fetch for options that are missing availableUnits
        if (options.isEmpty()) return WarmupResults.EMPTY

        val inventoryKeys = options
            .mapNotNullToSet { it.maybeGetInventoryKey() }

        if (inventoryKeys.isEmpty()) {
            return WarmupResults.EMPTY
        }

        return WarmupResults(
            inventoryQuantityMap = productOptionAvailableInventoryFetcher.getAvailableUnits(inventoryKeys),
        )
    }

    override fun filter(value: ProductOption, warmupResults: WarmupResults): ProductOption {
        if (warmupResults.isEmpty) return value

        val inventoryKey = value.maybeGetInventoryKey() ?: return value
        val availableUnits = warmupResults.inventoryQuantityMap[inventoryKey] ?: return value
        return value.copy(availableUnits = availableUnits.asNullableLong)
    }

    internal data class WarmupResults(
        val inventoryQuantityMap: Map<OptionInventoryKey, InventoryQuantity>,
    ) {
        val isEmpty = inventoryQuantityMap.isEmpty()

        companion object {
            val EMPTY = WarmupResults(mapOf())
        }
    }
}
