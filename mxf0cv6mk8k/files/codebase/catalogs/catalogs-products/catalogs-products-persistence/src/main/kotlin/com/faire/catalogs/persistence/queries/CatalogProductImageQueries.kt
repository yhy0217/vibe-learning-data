package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.yawn.query.YawnQueryOrder
import org.hibernate.NullPrecedence

object CatalogProductImageQueries {
    fun findImageUrlsByProductTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, String> {
        if (tokens.isEmpty()) {
            return mapOf()
        }

        return tokens.mapNotNull { productToken ->
            val imageUrl = findProductImageUrl(session, productToken)
                ?: findOptionImageUrl(session, productToken)
            imageUrl?.let { productToken to it }
        }.toMap()
    }

    private fun findProductImageUrl(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): String? {
        return session.createYawnProjectedCriteria(DbCatalogProductTable) { products ->
            val images = join(products.images)
            addEq(products.token, productToken)
            order(YawnQueryOrder.asc(images.sequence, NullPrecedence.LAST))
            orderAsc(images.token)
            project(images.url)
        }.maxResults(1).uniqueResult()?.takeIf { url -> url.isNotBlank() }
    }

    private fun findOptionImageUrl(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): String? {
        return session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { options ->
            val images = join(options.images)
            addEq(options.productToken, productToken)
            addEq(options.states.lifecycleState, PUBLISHED)
            addEq(options.states.state, FOR_SALE)
            order(YawnQueryOrder.asc(images.sequence, NullPrecedence.LAST))
            orderAsc(images.token)
            project(images.url)
        }.maxResults(1).uniqueResult()?.takeIf { url -> url.isNotBlank() }
    }
}
