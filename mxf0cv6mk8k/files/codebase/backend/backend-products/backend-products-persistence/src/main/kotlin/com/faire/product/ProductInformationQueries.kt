// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.ProductInformation

object ProductInformationQueries : EntityQueries<DbProductInformation>(DbProductInformation::class.java) {
    fun getEntitiesByKeys(
        session: ReadSession,
        keys: Set<ProductInformationKey>,
    ): Map<ProductInformationKey, DbProductInformation> {
        return session.createYawnCriteria(DbProductInformationTable) { productInformation ->
            addIn(productInformation.productToken, keys.map { it.productToken })
            addIn(productInformation.fieldName, keys.map { it.fieldName })
        }.list()
            .asSequence()
            .map { ProductInformationKey(it.productToken, it.fieldName) to it }
            .filter { (key, _) -> key in keys }
            .toMap()
    }

    fun singleOrNullByProductTokenAndFieldName(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        fieldName: ProductInformation.FieldName,
    ): DbProductInformation? {
        return session.createYawnCriteria(DbProductInformationTable) { productInformation ->
            addEq(productInformation.productToken, productToken)
            addEq(productInformation.fieldName, fieldName)
        }.uniqueResult()
    }

    data class ProductInformationKey(
        val productToken: Token<PRODUCT>,
        val fieldName: ProductInformation.FieldName,
    )
}
