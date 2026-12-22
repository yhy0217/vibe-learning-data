package com.faire.catalogs.products.preorder

import com.faire.brands.BrandEvent
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider

internal data class PacificDayBoundaryProducts(
    val productToConvert: Product,
    val productToUnpublish: Product,
) {
    companion object {
        fun build(productBuilderProvider: Provider<ProductBuilder>, brand: BrandEvent): PacificDayBoundaryProducts {
            val productToConvert = productBuilderProvider.get()
                .setKeepActivePastOrderByDate(true)
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "S")),
                    orderabilityType = PREORDER,
                    expectedShipDate = PacificDayBoundaries.NOV_18,
                )
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "M")),
                    orderabilityType = PREORDER,
                    expectedShipDate = PacificDayBoundaries.NOV_18,
                )
                .build(brand)
            val productToUnpublish = productBuilderProvider.get()
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "S")),
                    orderabilityType = PREORDER,
                    expectedShipDate = PacificDayBoundaries.NOV_18.plusDays(7),
                    stopSellingAt = PacificDayBoundaries.NOV_18,
                )
                .addOrderabilityProductOption(
                    productVariants = listOf(ProductVariation("Size", "M")),
                    orderabilityType = PREORDER,
                    expectedShipDate = PacificDayBoundaries.NOV_18.plusDays(7),
                    stopSellingAt = PacificDayBoundaries.NOV_18,
                )
                .build(brand)
            return PacificDayBoundaryProducts(productToConvert, productToUnpublish)
        }
    }
}
