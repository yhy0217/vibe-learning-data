package com.faire.catalogs.bulk_products.service

internal class ProductOrOptionDataRowChunk(
    val key: String?,
    val productOrOptionDataRows: List<ProductOrOptionDataRow>,
) : Iterable<ProductOrOptionDataRow> by productOrOptionDataRows
