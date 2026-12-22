package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout.persistence.CategoryQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductTreeNodesFetcher @Inject internal constructor(
    private val transactor: Transactor,
) : ProductTreeNodesFetcher {

    override fun fetchTreeNodePathIdentifiers(
        productToken: Token<TokenType.PRODUCT>,
        treeLevel: Int,
    ): List<String> {
        return transactor.callReplicaReadOnly { session ->
            CategoryQueries.fetchTreeNodePathIdentifiersByProduct(
                session,
                productToken,
                treeLevel,
            )
        }
    }
}
