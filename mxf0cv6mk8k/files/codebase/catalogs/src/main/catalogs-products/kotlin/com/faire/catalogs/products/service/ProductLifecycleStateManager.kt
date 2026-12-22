@file:TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)

package com.faire.catalogs.products.service

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.product_change_history.api.ProductChangeSourceContext
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Support higher-level product lifecycle state modifications.
 *
 * These could potentially be an RPC to the catalogs service someday.
 */
@Singleton
class ProductLifecycleStateManager @Inject internal constructor(
    private val transactor: Transactor,
    private val productLifecycleStateService: ProductLifecycleStateService,
    private val productFetcher: CatalogProductFetcher,
    private val productChangeSourceContext: ProductChangeSourceContext,
) {
    /**
     * Soft-deletes the product with the given [productToken].
     *
     * This method should be called after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependent on them.
     */
    fun softDelete(
        productToken: Token<PRODUCT>,
        changeSource: ProductCreationSource? = null,
    ) = changeLifecycleState(productToken, SOFT_DELETED, changeSource)

    /**
     * Marks the product with the given [productToken] as UNPUBLISHED.
     *
     * This method should be called after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependent on them.
     */
    fun unpublish(
        productToken: Token<PRODUCT>,
        changeSource: ProductCreationSource? = null,
    ) = changeLifecycleState(productToken, UNPUBLISHED, changeSource)

    /**
     * Marks the product with the given [productToken] as PUBLISHED.
     *
     * This method should be called after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependent on them.
     */
    fun publish(
        productToken: Token<PRODUCT>,
        changeSource: ProductCreationSource? = null,
    ) = changeLifecycleState(productToken, PUBLISHED, changeSource)

    /**
     * Marks the product with the given [productToken] as DRAFT.
     *
     * This method should be called after all changes to the product and option properties have been done,
     * and all the option states have been set, since the state of the product is dependent on them.
     */
    fun makeDraft(
        productToken: Token<PRODUCT>,
        changeSource: ProductCreationSource? = null,
    ) = changeLifecycleState(productToken, DRAFT, changeSource)

    private fun changeLifecycleState(
        productToken: Token<PRODUCT>,
        nextState: Product.LifecycleState,
        changeSource: ProductCreationSource? = null,
    ) {
        productChangeSourceContext.withChangeSource(changeSource) {
            transactor.callPrimary { session ->
                productLifecycleStateService.updateProductLifecycleState(
                    session = session,
                    dbProduct = productFetcher.findMutableByToken(session, productToken),
                    state = nextState,
                    shouldNotifyBackInStock = false,
                    productCreationSource = changeSource,
                )
            }
        }
    }
}
