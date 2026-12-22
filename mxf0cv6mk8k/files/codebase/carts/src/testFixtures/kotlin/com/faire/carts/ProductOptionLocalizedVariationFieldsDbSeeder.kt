package com.faire.carts

import com.faire.carts.persistence.DbProductOptionLocalizedVariationFields
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class ProductOptionLocalizedVariationFieldsDbSeeder @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun seed(productOptionToken: Token<PRODUCT_OPTION>, styleName: String, styleGroupName: String) {
        transactor.callPrimary { session ->
            DbProductOptionLocalizedVariationFields.Factory.create(
                session = session,
                productOptionToken = productOptionToken,
                localeId = LocaleKey.ENGLISH,
                variationFields = VariationFields(styleName = styleName, styleGroupName = styleGroupName),
            )
        }
    }
}
