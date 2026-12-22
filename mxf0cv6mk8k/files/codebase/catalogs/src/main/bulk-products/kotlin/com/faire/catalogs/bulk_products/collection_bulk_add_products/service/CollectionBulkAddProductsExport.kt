package com.faire.catalogs.bulk_products.collection_bulk_add_products.service

internal sealed interface CollectionBulkAddProductsExport {
    class Generated(val bytes: ByteArray) : CollectionBulkAddProductsExport

    data object TooLarge : CollectionBulkAddProductsExport
}
