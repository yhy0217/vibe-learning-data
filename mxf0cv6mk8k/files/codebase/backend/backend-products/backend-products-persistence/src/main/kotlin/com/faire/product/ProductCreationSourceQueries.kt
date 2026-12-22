// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product
import org.joda.time.DateTime

object ProductCreationSourceQueries : EntityQueries<DbProductCreationSource>(DbProductCreationSource::class.java) {
    fun existsByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            addEq(creationSources.productToken, productToken)
        }.exists()
    }

    fun singleOrNullByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductCreationSource? {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            addEq(creationSources.productToken, productToken)
        }.uniqueResult()
    }

    fun findCreationSourceForProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbProductCreationSource? {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            addEq(creationSources.productToken, productToken)
        }.maxBy { createdAt }
    }

    fun existsByProductTokenAndCreatedWith(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        createdWith: Product.CreatedWith,
    ): Boolean {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            addEq(creationSources.productToken, productToken)
            addEq(creationSources.createdWith, createdWith)
        }.exists()
    }

    fun getNumProductsImportedFromShopify(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Long {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            addEq(creationSources.brandToken, brandToken)
            addEq(creationSources.createdWith, Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY)
        }.rowCount()
    }

    fun anyProductsExistByCreationSourceAndStates(
        session: ReadSession,
        brandToken: Token<BRAND>,
        lifecycleStates: Set<Product.LifecycleState>,
        states: Set<Product.State>,
        createdAt: DateTime,
        createdWith: Product.CreatedWith,
    ): Boolean {
        return session.createYawnCriteria(DbProductCreationSourceTable) { creationSources ->
            val dbProducts = join(creationSources.product)
            addEq(dbProducts.brandToken, brandToken)
            addIn(dbProducts.states.lifecycleState, lifecycleStates)
            addIn(dbProducts.states.state, states)
            addGe(creationSources.createdAt, createdAt)
            addEq(creationSources.createdWith, createdWith)
        }.exists()
    }
}
