package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.LeanProductTile

interface LeanProductTileFetcher {
    fun fetchLeanProductTile(productToken: Token<PRODUCT>): LeanProductTile?
}
