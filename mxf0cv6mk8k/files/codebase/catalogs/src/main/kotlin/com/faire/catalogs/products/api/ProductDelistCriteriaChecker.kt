package com.faire.catalogs.products.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession

interface ProductDelistCriteriaChecker {
    fun shouldBeDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean
}
