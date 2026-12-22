package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BlacklistRequest.BlacklistAction.ACTIVE_BRAND

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object FaireBrandBlacklistQueries {
    fun isBlacklistedFromBeingActive(session: ReadSession, brandToken: Token<BRAND>): Boolean {
        return session.createYawnCriteria(DbFaireBrandBlacklistTable) { blacklists ->
            addEq(blacklists.brandToken, brandToken)
            addEq(blacklists.action, ACTIVE_BRAND)
            addEq(blacklists.deleted, false)
        }.exists()
    }
}
