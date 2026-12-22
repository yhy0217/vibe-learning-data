package com.faire.product.customization_fields

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendProductCustomizationTable
import com.faire.product.DbBackendProductTable
import com.faire.proto.data.Product.LifecycleState.PUBLISHED

internal object CustomizationFieldsAnnouncementBannerQueries {
    fun existsActiveOnPublishedProductByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Boolean {
        return session.createYawnCriteria(DbBackendProductTable) { products ->
            addEq(products.brandToken, brandToken)
            addEq(products.states.lifecycleState, PUBLISHED)
            addExists(DbBackendProductCustomizationTable.forSubQuery()) { customizations ->
                addEq(customizations.active, true)
                addEq(customizations.productToken, products.token)
            }
        }.exists()
    }
}
