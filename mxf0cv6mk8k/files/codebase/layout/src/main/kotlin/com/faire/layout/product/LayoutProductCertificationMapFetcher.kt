package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.ProductCertificationQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCertificationType
import com.faire.taxes.ProductCertificationMapFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
internal class LayoutProductCertificationMapFetcher @Inject constructor(
    private val transactor: Transactor,
) : ProductCertificationMapFetcher {
    override fun getProductCertificationMapByProductTokens(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Set<ProductCertificationType>> {
        return transactor.callReplicaReadOnly { session ->
            productTokens.chunked(IN_CLAUSE_CHUNK_SIZE) { tokens ->
                ProductCertificationQueries.findActiveByProductTokens(session, tokens)
            }
                .flatten()
                .groupBy(
                    keySelector = { it.productToken },
                    valueTransform = { it.certificationType },
                )
                .mapValues { it.value.toSet() }
        }
    }
}
