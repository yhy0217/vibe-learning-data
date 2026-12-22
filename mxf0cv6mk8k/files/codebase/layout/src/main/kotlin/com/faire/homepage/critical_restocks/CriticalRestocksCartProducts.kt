package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal data class CriticalRestocksCartProducts(val productTokens: Set<Token<PRODUCT>>) {
    companion object {
        val NONE = CriticalRestocksCartProducts(setOf())
    }
}
