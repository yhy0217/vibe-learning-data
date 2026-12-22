package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.project.YawnProjection

internal object ProductCustomizationQueries :
    EntityWithTokenQueries<DbProductCustomization, PRODUCT_CUSTOMIZATION>(DbProductCustomization::class.java) {
    fun findActiveRequiredCustomizationsByProductToken(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, List<Token<PRODUCT_CUSTOMIZATION>>> {
        return session.createYawnCriteria(DbProductCustomizationTable) { productCustomization ->
            addIn(productCustomization.productToken, productTokens)
            addEq(productCustomization.active, true)
            addEq(productCustomization.required, true)
        }.list().groupBy { it.productToken }.mapValues { it.value.map { it.token } }
    }

    fun getProductCustomizationsDataForCartItemIssuesValidation(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductCustomization> {
        return session.createYawnCriteria(DbProductCustomizationTable) { customization ->
            addIn(customization.productToken, productTokens)
            addEq(customization.active, true)
        }.list()
    }

    @YawnProjection
    internal data class ProductCustomizationDataForCartItemIssuesValidation(
        val productToken: Token<PRODUCT>,
        val token: Token<PRODUCT_CUSTOMIZATION>,
        val required: Boolean,
    )
}
