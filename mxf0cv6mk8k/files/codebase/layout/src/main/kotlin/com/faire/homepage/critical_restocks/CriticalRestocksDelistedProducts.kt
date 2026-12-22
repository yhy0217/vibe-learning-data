package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT

internal data class CriticalRestocksDelistedProducts(val productTokens: Set<Token<PRODUCT>>)
