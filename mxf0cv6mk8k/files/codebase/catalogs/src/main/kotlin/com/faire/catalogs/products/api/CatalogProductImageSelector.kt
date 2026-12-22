package com.faire.catalogs.products.api

import com.faire.proto.data.Image
import com.faire.proto.data.Product

/** Selects a representative image from a product for use in catalogs payloads. */
interface CatalogProductImageSelector {
    fun selectProductImage(product: Product): Image?
}
