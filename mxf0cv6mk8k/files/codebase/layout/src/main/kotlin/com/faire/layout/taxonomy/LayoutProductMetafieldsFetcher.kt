package com.faire.layout.taxonomy

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.DbProductMetafield
import com.faire.layout.persistence.ProductMetafieldQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.taxonomy.ProductMetafield
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductMetafieldsFetcher @Inject constructor(
    private val transactor: Transactor,
) {
    fun getMetafieldsForProduct(productToken: Token<PRODUCT>): List<ProductMetafield> {
        return transactor.callReplicaReadOnly { session ->
            ProductMetafieldQueries.findByProductToken(session, productToken).map { it.toProductMetafield() }
        }
    }

    fun getMetafieldsForProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<ProductMetafield>> {
        if (productTokens.isEmpty()) {
            return mapOf()
        }

        return ProductMetafieldQueries.findByProductTokens(session, productTokens)
            .map { it.toProductMetafield() }
            .groupBy { it.productToken }
    }
}

private fun DbProductMetafield.toProductMetafield(): ProductMetafield {
    return ProductMetafield(
        productToken = productToken,
        name = name,
        value = value,
        relevance = relevance,
        modelVersion = modelVersion,
    )
}
