package com.faire.catalogs.products.certifications.service

import com.faire.catalogs.persistence.queries.ProductCertificationQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.ProductCertificationType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ProductCertificationsService @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun getProductCertifications(
        productToken: Token<PRODUCT>,
    ): List<ProductCertificationType> {
        return transactor.callPrimaryReadOnly { session ->
            ProductCertificationQueries.findActiveByProductTokens(session, listOf(productToken))
                .map { it.certificationType }
        }
    }
}
