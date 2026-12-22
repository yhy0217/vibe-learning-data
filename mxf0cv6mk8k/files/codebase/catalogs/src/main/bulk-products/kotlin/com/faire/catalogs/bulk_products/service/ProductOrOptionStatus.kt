package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.ImportException
import com.faire.proto.data.BulkProductImportIssue.Code.SYS_UNEXPECTED
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption

/**
 * The value for status could be:
 * Backordered / Out of Stock / Inactive: in attribute editor and when exporting.
 * Active: in attribute editor, old import, and when exporting
 * Draft: in import, edit, and when exporting
 * Published: in import and edit
 * Unpublished / Deleted: in edit
 */
internal enum class ProductOrOptionStatus {
    PUBLISHED,
    UNPUBLISHED,
    DELETED,
    DRAFT,
    ACTIVE,
    INACTIVE,
    BACKORDERED,
    OUT_OF_STOCK,
    ;

    fun toLifecycleState(): Product.LifecycleState {
        return when (this) {
            ACTIVE, BACKORDERED, OUT_OF_STOCK, PUBLISHED -> Product.LifecycleState.PUBLISHED
            UNPUBLISHED, INACTIVE -> Product.LifecycleState.UNPUBLISHED
            DELETED -> Product.LifecycleState.SOFT_DELETED
            DRAFT -> Product.LifecycleState.DRAFT
        }
    }

    fun toProductCollectionState(): ProductCollection.State {
        return when (this) {
            ACTIVE, BACKORDERED, OUT_OF_STOCK, PUBLISHED -> ProductCollection.State.PUBLISHED
            UNPUBLISHED, INACTIVE -> ProductCollection.State.DRAFT
            DELETED -> ProductCollection.State.DELETED
            DRAFT -> ProductCollection.State.DRAFT
        }
    }

    companion object {
        fun from(product: Product): ProductOrOptionStatus? {
            val lifecycleState = product.lifecycleState
            val state = product.state
            val backorderedUntilDate = product.backorderedUntilDate

            return when {
                lifecycleState == Product.LifecycleState.DRAFT -> DRAFT
                lifecycleState == Product.LifecycleState.PUBLISHED && state == Product.State.FOR_SALE -> ACTIVE
                lifecycleState == Product.LifecycleState.PUBLISHED &&
                    state == Product.State.SALES_PAUSED &&
                    backorderedUntilDate != null -> BACKORDERED
                lifecycleState == Product.LifecycleState.PUBLISHED &&
                    state == Product.State.SALES_PAUSED &&
                    backorderedUntilDate == null -> OUT_OF_STOCK
                lifecycleState == Product.LifecycleState.UNPUBLISHED -> INACTIVE
                else -> null
            }
        }

        fun from(option: ProductOption): ProductOrOptionStatus {
            return when (option.lifecycleState) {
                Product.LifecycleState.PUBLISHED -> PUBLISHED
                Product.LifecycleState.SOFT_DELETED -> DELETED
                Product.LifecycleState.UNPUBLISHED, Product.LifecycleState.DRAFT -> UNPUBLISHED
                // TODO(james.o): localize this error?
                null -> throw ImportException(
                    BulkImportError(
                        englishMessage = "Option does not have a state",
                        localizedMessage = "Option does not have a state",
                        code = SYS_UNEXPECTED,
                    ),
                )
            }
        }

        fun from(pcState: ProductCollection.State, isSellable: Boolean): ProductOrOptionStatus {
            return when (pcState) {
                ProductCollection.State.PUBLISHED -> if (isSellable) PUBLISHED else OUT_OF_STOCK
                ProductCollection.State.DELETED -> DELETED
                ProductCollection.State.ARCHIVED, ProductCollection.State.DRAFT -> UNPUBLISHED
                ProductCollection.State.STATE_UNKNOWN -> throw ImportException(
                    BulkImportError(
                        englishMessage = "Product Collection does not have a state",
                        localizedMessage = "Product Collection does not have a state",
                        code = SYS_UNEXPECTED,
                    ),
                )
            }
        }
    }
}
