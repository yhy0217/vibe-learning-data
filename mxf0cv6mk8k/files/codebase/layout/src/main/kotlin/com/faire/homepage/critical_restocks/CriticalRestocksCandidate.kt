package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import org.joda.time.DateTime

internal data class CriticalRestocksCandidate(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val dueFinal: Double,
    val lastOrderedAt: DateTime,
)
