package com.faire.catalogs.bulk_products.admin.product_csv.export.service

import com.faire.proto.data.Product

internal object CsvImageColumnCountResolver {
    fun countImageColumnsIn(products: Iterable<Product>): Int {
        return products.maxOfOrNull { product ->
            (listOf(product.images) + product.options.map { it.images }).maxOf { it.size }
        } ?: 0
    }
}
