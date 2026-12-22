package com.faire.layout.product_page

/** Keeps the PDP evergreen-preorder grid built by [ProductPagePreorderGridSduiProducerRecommender] on whole rows. */
internal object PreorderGridRowTruncator {
    /**
     * A partially filled last row only looks intentional when the season filled the requested product
     * count, so anything shorter falls back to the two-row minimum.
     */
    fun <T> toWholeRows(products: List<T>, numProducts: Int, gridWidth: Int, minProducts: Int): List<T> =
        if (products.size < numProducts && products.size % gridWidth != 0) {
            products.take(minProducts)
        } else {
            products
        }
}
