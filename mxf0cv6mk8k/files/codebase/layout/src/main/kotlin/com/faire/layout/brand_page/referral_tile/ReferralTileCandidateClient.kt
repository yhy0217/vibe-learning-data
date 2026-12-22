package com.faire.layout.brand_page.referral_tile

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER

interface ReferralTileCandidateClient {
    fun selectTopOne(retailerToken: Token<RETAILER>, userToken: Token<USER>): ReferralTileServingDecision?
}

class ReferralTileRpcCanceledException(cause: Throwable) : RuntimeException("R2B referral tile RPC was canceled", cause)
