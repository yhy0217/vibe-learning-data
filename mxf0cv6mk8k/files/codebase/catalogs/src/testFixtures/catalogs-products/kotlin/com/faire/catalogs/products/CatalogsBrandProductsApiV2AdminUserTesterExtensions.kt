package com.faire.catalogs.products

import com.faire.catalogs.products.endpoint.GetBrandProductForEditorAction
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.languages.Language
import com.faire.proto.products.GetBrandProductResponse

internal fun AdminUserTester.getBrandProductResponse(
    productToken: Token<PRODUCT>,
    includeInactivePrepacks: Boolean = false,
    overrideLanguage: Language? = null,
    includeTranslationOverrides: Boolean = false,
): GetBrandProductResponse {
    return action<GetBrandProductForEditorAction>().getProduct(
        productToken = productToken.id,
        includeInactivePrepacks = includeInactivePrepacks,
        overrideLanguage = overrideLanguage,
        includeTranslationOverrides = includeTranslationOverrides,
    )
}
