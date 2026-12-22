package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.SoftAssertions

/**
 * Provides a "spy" implementation of [CatalogsProductLifecycleStateChangeListener]. Can be bound easily via
 * [SpyProductLifecycleStateChangeListenerModule].
 */
@Singleton
internal class SpyProductLifecycleStateChangeListener @Inject constructor() : CatalogsProductLifecycleStateChangeListener {
    private val onProductDeletedTokens = mutableListOf<Token<PRODUCT>>()
    var throwOnProductDeleted: Exception? = null

    override fun onProductDeleted(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (throwOnProductDeleted != null) {
            throw throwOnProductDeleted!!
        }

        onProductDeletedTokens += dbProduct.token
        super.onProductDeleted(session, dbProduct)
    }

    private val onProductFirstPublishedTokens = mutableListOf<Token<PRODUCT>>()
    var throwOnProductFirstPublished: Exception? = null

    override fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (throwOnProductFirstPublished != null) {
            throw throwOnProductFirstPublished!!
        }

        onProductFirstPublishedTokens += dbProduct.token
        super.onProductFirstPublished(session, dbProduct)
    }

    private val onProductPublishedTokens = mutableListOf<Token<PRODUCT>>()
    var throwOnProductPublished: Exception? = null

    override fun onProductPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (throwOnProductPublished != null) {
            throw throwOnProductPublished!!
        }

        onProductPublishedTokens += dbProduct.token
        super.onProductPublished(session, dbProduct)
    }

    private val onProductOptionDeletedTokens = mutableListOf<Token<PRODUCT_OPTION>>()
    var throwOnProductOptionDeleted: Exception? = null

    override fun onProductOptionDeleted(session: WriteSession, dbProductOption: DbCatalogProductOption) {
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
        dbProduct: DbCatalogProduct,
        oldState: Product.LifecycleState,
        newState: Product.LifecycleState,
    ) {
        if (throwBeforeStateChange != null) {
            throw throwBeforeStateChange!!
        }

        beforeStateChangeTokens += dbProduct.token
        super.beforeStateChange(session, dbProduct, oldState, newState)
    }

    fun clear() {
        onProductDeletedTokens.clear()
        onProductFirstPublishedTokens.clear()
        onProductPublishedTokens.clear()
        onProductOptionDeletedTokens.clear()
        beforeStateChangeTokens.clear()
    }

    fun assertCalls(
        onProductDeletedTokens: List<Token<PRODUCT>> = listOf(),
        onProductFirstPublishedTokens: List<Token<PRODUCT>> = listOf(),
        onProductPublishedTokens: List<Token<PRODUCT>> = listOf(),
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
            soft.assertThat(this.onProductPublishedTokens)
                .`as` { "onProductPublishedTokens" }
                .containsExactlyInAnyOrderElementsOf(onProductPublishedTokens)
            soft.assertThat(this.onProductOptionDeletedTokens)
                .`as` { "onProductOptionDeletedTokens" }
                .containsExactlyInAnyOrderElementsOf(onProductOptionDeletedTokens)
            soft.assertThat(this.beforeStateChangeTokens)
                .`as` { "beforeStateChangeTokens" }
                .containsExactlyInAnyOrderElementsOf(beforeStateChangeTokens)
        }
    }
}
