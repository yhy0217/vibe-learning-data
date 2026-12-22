package com.faire.catalogs.bulk_products.collection_bulk_add_products.service

import com.faire.xlsx.columns.ColumnIdentifier

internal enum class CollectionBulkAddProductsColumnIdentifier(override val value: String) : ColumnIdentifier {
    INSTRUCTIONS("instructions"),
    SKU("sku"),
    PRODUCT_NAME("product_name"),
    PRODUCT_TYPE("product_type"),
    TAGS("tags"),
    REASON("reason"),
}
