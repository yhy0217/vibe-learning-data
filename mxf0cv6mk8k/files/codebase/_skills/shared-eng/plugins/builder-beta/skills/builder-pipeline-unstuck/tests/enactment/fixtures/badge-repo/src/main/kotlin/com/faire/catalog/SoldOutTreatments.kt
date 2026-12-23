package com.faire.catalog

data class Product(val token: String, val inStock: Boolean)

data class ProductTile(val product: Product, val greyedOut: Boolean, val badge: String?)

/**
 * Sold-out treatment for the brand page "New arrivals" and "Restocked" rails.
 *
 * Removes a sold-out product from the rail. A buyer never sees it.
 */
class BrandPageSoldOutTreatmentClassic {
  fun apply(products: List<Product>): List<ProductTile> =
    products.filter { it.inStock }.map { ProductTile(it, greyedOut = false, badge = null) }
}

/**
 * Sold-out treatment for the brand page "Featured" and "Seasonal picks" rails.
 *
 * Keeps a sold-out product in the rail, greyed out and badged.
 */
class BrandPageSoldOutTreatmentModern {
  fun apply(products: List<Product>): List<ProductTile> =
    products.map {
      ProductTile(it, greyedOut = !it.inStock, badge = if (it.inStock) null else "Sold out")
    }
}
