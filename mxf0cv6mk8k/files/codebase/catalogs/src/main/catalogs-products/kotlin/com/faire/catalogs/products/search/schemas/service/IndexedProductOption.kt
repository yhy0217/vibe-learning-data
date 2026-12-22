package com.faire.catalogs.products.search.schemas.service

/**
 * Represents a product option that has been indexed for search.
 * It is embedded in the [IndexedProduct] schema.
 *
 * @property token The token of the product option.
 * @property name The name of the product option.
 * @property sku The SKU of the product option, nullable.
 * @property expectedShipDate The expected ship date of the product option as a timestamp in millis.
 * @property expectedShipWindowDays The expected shipping window duration in days for the product option.
 * @property fulfillmentStrategy The fulfillment strategy for the product option.
 */
internal data class IndexedProductOption(
    val token: String,
    val name: String,
    val sku: String?,
    val expectedShipDate: Long?,
    val expectedShipWindowDays: Int?,
    val fulfillmentStrategy: String,
)
