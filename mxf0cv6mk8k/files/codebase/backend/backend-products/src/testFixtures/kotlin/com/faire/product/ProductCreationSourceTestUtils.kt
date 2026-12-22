package com.faire.product

import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductCreationSourceTestUtils @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun countForProduct(productToken: String): Long {
        return transactor.callPrimary { session ->
            session.createYawnCriteria(DbProductCreationSourceTable) { productCreationSources ->
                addEq(productCreationSources.product, productToken.toToken<PRODUCT>())
            }.rowCount()
        }
    }

    fun findForProduct(productToken: String): ProductCreationSource? {
        return transactor.callPrimary { session ->
            val dbSource = session.createYawnCriteria(DbProductCreationSourceTable) { productCreationSources ->
                addEq(productCreationSources.product, productToken.toToken<PRODUCT>())
                orderAsc(productCreationSources.id)
            }.uniqueResult()
            if (dbSource != null) {
                ProductCreationSource.fromProductEntity(session, dbSource)
            } else {
                null
            }
        }
    }

    fun findForProductOption(productOptionToken: String): ProductCreationSource? {
        return transactor.callPrimary { session ->
            val dbSource = session.createYawnCriteria(DbProductOptionCreationSourceTable) { productOptionCreationSources ->
                addEq(productOptionCreationSources.productOptionToken, productOptionToken.toToken<PRODUCT_OPTION>())
            }.uniqueResult()
            if (dbSource != null) {
                ProductCreationSource.fromProductOptionEntity(session, dbSource)
            } else {
                null
            }
        }
    }
}

private fun ProductCreationSource.Companion.fromProductEntity(
    session: ReadSession,
    dbProductCreationSource: DbProductCreationSource,
): ProductCreationSource {
    return ProductCreationSource(
        createdBy = dbProductCreationSource.createdBy,
        createdByUserToken = dbProductCreationSource.createdByUserToken,
        createdWith = dbProductCreationSource.createdWith,
        createdWithApiPartnerToken = dbProductCreationSource.createdWithApiPartnerToken,
    )
}

private fun ProductCreationSource.Companion.fromProductOptionEntity(
    session: ReadSession,
    dbProductOptionCreationSource: DbProductOptionCreationSource,
): ProductCreationSource {
    return ProductCreationSource(
        createdBy = dbProductOptionCreationSource.createdBy,
        createdByUserToken = dbProductOptionCreationSource.createdByUserToken,
        createdWith = dbProductOptionCreationSource.createdWith,
        createdWithApiPartnerToken = dbProductOptionCreationSource.createdWithApiPartnerToken,
    )
}
