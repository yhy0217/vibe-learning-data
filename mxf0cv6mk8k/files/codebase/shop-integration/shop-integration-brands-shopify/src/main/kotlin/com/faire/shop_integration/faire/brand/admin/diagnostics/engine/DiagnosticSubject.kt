package com.faire.shop_integration.faire.brand.admin.diagnostics.engine

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.Id
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal data class DiagnosticSubject(
    val brandToken: Token<BRAND>,
    val posProductId: Id<DbPosProduct>? = null,
    val focusedOptionId: Id<DbPosProductOption>? = null,
    val faireProductToken: Token<PRODUCT>? = null,
    val faireOptionToken: Token<PRODUCT_OPTION>? = null,
)
