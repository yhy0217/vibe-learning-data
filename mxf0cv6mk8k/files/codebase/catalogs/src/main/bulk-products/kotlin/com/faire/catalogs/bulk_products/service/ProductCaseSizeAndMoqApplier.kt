package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.ProductOrOptionData
import com.faire.proto.data.Product

private const val DEFAULT_MOQ = 0L

internal object ProductCaseSizeAndMoqApplier {
    fun setCaseSizeAndMoq(
        product: Product,
        productOrOptionData: ProductOrOptionData,
        caseQuantity: Long?,
    ): Product {
        return if (productOrOptionData.noSellingMethod()) {
            when (productOrOptionData.minOrderQuantityType) {
                MinOrderQuantityType.CASE_PACK -> product.copy(
                    unitMultiplier = caseQuantity,
                    minOrderQuantity = productOrOptionData.minOrderQuantity?.toLong() ?: DEFAULT_MOQ,
                    perStyleMinOrderQuantity = 0L,
                )
                MinOrderQuantityType.OPEN_PACK -> product.copy(
                    unitMultiplier = 1L,
                    minOrderQuantity = 0L,
                    perStyleMinOrderQuantity = productOrOptionData.minOrderQuantity?.toLong(),
                )
                null -> product
            }
        } else {
            val minOrderQuantity = productOrOptionData.minOrderQuantity!!.toLong()

            when (productOrOptionData.getSellingMethod()!!) {
                SellingMethod.BY_THE_ITEM -> product.copy(
                    unitMultiplier = 1L,
                    minOrderQuantity = minOrderQuantity,
                    perStyleMinOrderQuantity = 0L,
                )
                SellingMethod.BY_THE_CASE -> product.copy(
                    unitMultiplier = caseQuantity,
                    minOrderQuantity = minOrderQuantity,
                    perStyleMinOrderQuantity = 0L,
                )
                SellingMethod.OPEN_SIZING -> product.copy(
                    unitMultiplier = 1L,
                    minOrderQuantity = 0L,
                    perStyleMinOrderQuantity = minOrderQuantity,
                )
            }
        }
    }
}
