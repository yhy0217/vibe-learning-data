// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.test.ResettableFake
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.SoftAssertions

/**
 * Provides a "spy" implementation of [ProductLifecycleStateChangeListener]. Can be bound easily via
 * [BackendSpyProductLifecycleStateChangeListenerModule].
 */
@Singleton
class BackendSpyProductLifecycleStateChangeListener @Inject internal constructor() :
    ProductLifecycleStateChangeListener,
    ResettableFake {
    private val onProductDeletedTokens = mutableListOf<Token<PRODUCT>>()
    var throwOnProductDeleted: Exception? = null

    override fun onProductDeleted(session: WriteSession, dbProduct: DbBackendProduct) {
        if (throwOnProductDeleted != null) {
            throw throwOnProductDeleted!!
        }

        onProductDeletedTokens += dbProduct.token
        super.onProductDeleted(session, dbProduct)
    }

    private val onProductFirstPublishedTokens = mutableListOf<Token<PRODUCT>>()
    var throwOnProductFirstPublished: Exception? = null

    override fun onProductFirstPublished(session: WriteSession, dbProduct: DbBackendProduct) {
        if (throwOnProductFirstPublished != null) {
            throw throwOnProductFirstPublished!!
        }

        onProductFirstPublishedTokens += dbProduct.token
        super.onProductFirstPublished(session, dbProduct)
    }

    private val onProductOptionDeletedTokens = mutableListOf<Token<PRODUCT_OPTION>>()
    var throwOnProductOptionDeleted: Exception? = null

    override fun onProductOptionDeleted(session: WriteSession, dbProductOption: DbBackendProductOption) {
        if (throwOnProductOptionDeleted != null) {
            throw throwOnProductOptionDeleted!!
        }

        onProductOptionDeletedTokens += dbProductOption.token
        super.onProductOptionDeleted(session, dbProductOption)
    }

    private val beforeStateChangeTokens = mutableListOf<Token<PRODUCT>>()
    var throwBeforeStateChange: Exception? = null

    override fun beforeStateChange(
        session: WriteSession,
        dbProduct: DbBackendProduct,
        oldState: Product.LifecycleState,
        newState: Product.LifecycleState,
    ) {
        if (throwBeforeStateChange != null) {
            throw throwBeforeStateChange!!
        }

        beforeStateChangeTokens += dbProduct.token
        super.beforeStateChange(session, dbProduct, oldState, newState)
    }

    override fun reset() {
        onProductDeletedTokens.clear()
        onProductFirstPublishedTokens.clear()
        onProductOptionDeletedTokens.clear()
        beforeStateChangeTokens.clear()
        throwOnProductDeleted = null
        throwOnProductFirstPublished = null
        throwOnProductOptionDeleted = null
        throwBeforeStateChange = null
    }

    fun clear() {
        reset()
    }

    fun assertCalls(
        onProductDeletedTokens: List<Token<PRODUCT>> = listOf(),
        onProductFirstPublishedTokens: List<Token<PRODUCT>> = listOf(),
        onProductOptionDeletedTokens: List<Token<PRODUCT_OPTION>> = listOf(),
        beforeStateChangeTokens: List<Token<PRODUCT>> = listOf(),
    ) {
        SoftAssertions.assertSoftly { soft ->
            soft.assertThat(this.onProductDeletedTokens)
                .`as` { "onProductDeletedTokens" }
                .containsExactlyInAnyOrderElementsOf(onProductDeletedTokens)
            soft.assertThat(this.onProductFirstPublishedTokens)
                .`as` { "onProductFirstPublishedTokens" }
                .containsExactlyInAnyOrderElementsOf(onProductFirstPublishedTokens)
            soft.assertThat(this.onProductOptionDeletedTokens)
                .`as` { "onProductOptionDeletedTokens" }
                .containsExactlyInAnyOrderElementsOf(onProductOptionDeletedTokens)
            soft.assertThat(this.beforeStateChangeTokens)
                .`as` { "beforeStateChangeTokens" }
                .containsExactlyInAnyOrderElementsOf(beforeStateChangeTokens)
        }
    }
}
