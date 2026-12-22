@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.products.entities

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * This class is used in the return value of some functions, in order to show if there is any updates on the
 * DbProductOption inside the functions. If the value is HAS_UPDATES, we may need to call the session.update
 * after the functions.
 *
 * https://docs.google.com/document/d/1lW3rDUJqoG2fX2nfbetIu3Atc9Hs9OSh0Xhi2QVIBvo/edit#
 */
sealed interface ProductOptionUpdateStatus : EntityUpdateStatus<ProductOptionUpdateStatus> {
    /** No updates have happened */
    data object NoUpdates : ProductOptionUpdateStatus {
        override val hasUpdates: Boolean = false

        override operator fun plus(right: ProductOptionUpdateStatus): ProductOptionUpdateStatus = right
    }

    /** An update of any kind has happened */
    data object HasUpdates : ProductOptionUpdateStatus {
        override val hasUpdates: Boolean = true

        override operator fun plus(right: ProductOptionUpdateStatus): ProductOptionUpdateStatus = this
    }

    companion object {
        val entries = setOf(NoUpdates, HasUpdates)

        fun from(hasUpdates: Boolean): ProductOptionUpdateStatus {
            return if (hasUpdates) HasUpdates else NoUpdates
        }
    }
}
