package com.faire.catalogs.bulk_products.service

internal object AsyncExportCatalog {
    fun getFileName(chunkNumber: Int): String {
        return "faire-products$chunkNumber.xlsx"
    }
}
