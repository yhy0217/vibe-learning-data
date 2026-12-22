@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.products.entities

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * This class is used in the return value of some functions, in order to show if there is any updates on the
 * DbProduct inside the functions. If the value is HAS_UPDATES, we may need to call the session.update
 * after the functions.
 *
 * https://docs.google.com/document/d/1lW3rDUJqoG2fX2nfbetIu3Atc9Hs9OSh0Xhi2QVIBvo/edit#
 */
sealed interface ProductUpdateStatus : EntityUpdateStatus<ProductUpdateStatus> {
    val hasProductUpdates: Boolean

    val productOptionUpdates: ProductOptionUpdateStatuses

    /**
     * Defines an update that has updates to the entity.
     */
    @Suppress("DataClassPrivateConstructor") // It's a best effort to prevent accidental instantiation
    data class HasUpdates internal constructor(
        override val hasProductUpdates: Boolean,
        override val productOptionUpdates: ProductOptionUpdateStatuses,
    ) : ProductUpdateStatus {
        override val hasUpdates: Boolean = true

        override operator fun plus(right: ProductUpdateStatus): ProductUpdateStatus {
            return when (right) {
                is HasUpdates -> {
                    HasUpdates(
                        hasProductUpdates || right.hasProductUpdates,
                        productOptionUpdates + right.productOptionUpdates,
                    )
                }
                is NoUpdates -> this
            }
        }

        companion object {
            // Small memory optimization to avoid recreating a reference
            private val fromProductUpdates = HasUpdates(
                hasProductUpdates = true,
                productOptionUpdates = ProductOptionUpdateStatuses.EMPTY,
            )

            internal fun from(hasProductUpdates: Boolean, optionUpdates: ProductOptionUpdateStatuses): HasUpdates {
                require(hasProductUpdates || !optionUpdates.isEmpty()) {
                    "At least one of hasProductUpdates or !optionUpdates.isEmpty() must be true"
                }

                return if (optionUpdates.isEmpty()) {
                    fromProductUpdates
                } else {
                    HasUpdates(hasProductUpdates, optionUpdates)
                }
            }
        }
    }

    /**
     * Defines an update that has no updates to the status.
     */
    data object NoUpdates : ProductUpdateStatus {
        override val hasUpdates: Boolean = false
        override val hasProductUpdates: Boolean = false
        override val productOptionUpdates: ProductOptionUpdateStatuses = ProductOptionUpdateStatuses.EMPTY

        override operator fun plus(right: ProductUpdateStatus): ProductUpdateStatus = right
    }

    companion object {
        val OnlyProductUpdates: ProductUpdateStatus = from(hasProductUpdates = true)

        fun from(
            hasProductUpdates: Boolean = false,
            productOptionUpdates: ProductOptionUpdateStatuses = ProductOptionUpdateStatuses.EMPTY,
        ): ProductUpdateStatus {
            return if (hasProductUpdates || !productOptionUpdates.isEmpty()) {
                HasUpdates.from(hasProductUpdates, productOptionUpdates)
            } else {
                NoUpdates
            }
        }
    }
}
