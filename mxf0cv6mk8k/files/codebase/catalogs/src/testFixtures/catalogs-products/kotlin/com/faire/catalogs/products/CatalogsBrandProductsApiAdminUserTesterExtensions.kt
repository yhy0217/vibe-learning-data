package com.faire.catalogs.products

import com.faire.catalogs.products.endpoint.GetBrandProductAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.languages.Language
import com.faire.proto.products.GetProductResponse

internal fun AdminUserTester.getProductResponse(
    productToken: Token<PRODUCT>,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): GetProductResponse {
    return action<GetBrandProductAction>().getProduct(
        productToken = productToken.id,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    )
}
