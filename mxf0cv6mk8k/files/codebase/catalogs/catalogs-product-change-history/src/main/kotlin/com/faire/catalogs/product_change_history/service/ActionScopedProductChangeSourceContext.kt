package com.faire.catalogs.product_change_history.service

import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_CHANGE_HISTORY)

/**
 * Mutable holder for ProductCreationSource that can be updated within an action scope.
 * This is needed because the change source is set dynamically during request processing,
 * not at the start of the action scope.
 */
internal class ProductCreationSourceHolder {
    var value: ProductCreationSource? = null
}

@Singleton
internal class ActionScopedProductChangeSourceContext @Inject constructor(
    private val actionScopedHolder: ActionScopedOptional<ProductCreationSourceHolder>,
) : ProductChangeSourceContext {

    override fun get(): ProductCreationSource? {
        return actionScopedHolder.getIfInScope()?.value
    }

    override fun set(changeSource: ProductCreationSource?) {
        val changeSourceHolder = actionScopedHolder.getIfInScope()

        if (changeSourceHolder == null) {
            logger.warn("Attempted to set ProductChangeSourceContext outside action scope")
            return
        }

        changeSourceHolder.value = changeSource
    }

    override fun clear() {
        val changeSourceHolder = actionScopedHolder.getIfInScope() ?: return
        changeSourceHolder.value = null
    }
}
