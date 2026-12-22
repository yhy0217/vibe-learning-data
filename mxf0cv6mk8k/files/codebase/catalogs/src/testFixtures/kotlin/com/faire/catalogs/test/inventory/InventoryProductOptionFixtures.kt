package com.faire.catalogs.test.inventory

import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation

object InventoryProductOptionFixtures {
    /**
     * A product option pinned to [brandAvailability]. Out-of-stock needs the negative `availableUnits` too, or
     * inventory recomputation puts the option back in stock.
     */
    fun inventoryOption(
        brandCode: String,
        lifecycleState: Product.LifecycleState,
        brandAvailability: Product.BrandAvailability,
    ): ProductOption = ProductOption(
        variations = listOf(ProductVariation("val", brandCode)),
        lifecycleState = lifecycleState,
        availableUnits = if (brandAvailability == Product.BrandAvailability.OUT_OF_STOCK) -1L else null,
        brandAvailability = brandAvailability,
        brandCode = brandCode,
    )
}
