package com.faire.catalogs.products.search.schemas.service

/**
 * This shared interface for a update version of [IndexedProduct] for updating indexed products to search indexes.
 * Depending on the [UpdateScope] type of update different implementations of this interface are used that will
 * have a different set of fields.
 */
internal abstract class IndexableUpdateProduct(open val token: String) {
    abstract fun getFieldsToUpdate(): Map<String, Any?>
}
