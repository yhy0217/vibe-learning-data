package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.ProductVideoQueries
import com.faire.persistence.Transactor
import com.faire.proto.video.ProductVideo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductVideosFetcher @Inject constructor(
    private val transactor: Transactor,
) {
    fun getPublishedForProduct(productToken: Token<PRODUCT>): List<ProductVideo> {
        return transactor.callReplicaReadOnly { session ->
            ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.toProto() }
        }
    }

    fun hasStagedForProductInBatch(productToken: Token<PRODUCT>, importBatchId: String): Boolean {
        return transactor.callReplicaReadOnly { session ->
            ProductVideoQueries.existsStagedForProductInBatch(session, productToken, importBatchId)
        }
    }

    fun getStagedForProductInBatch(productToken: Token<PRODUCT>, importBatchId: String): List<ProductVideo> {
        return transactor.callReplicaReadOnly { session ->
            ProductVideoQueries.findStagedForProductInBatch(session, productToken, importBatchId).map { it.toProto() }
        }
    }
}
