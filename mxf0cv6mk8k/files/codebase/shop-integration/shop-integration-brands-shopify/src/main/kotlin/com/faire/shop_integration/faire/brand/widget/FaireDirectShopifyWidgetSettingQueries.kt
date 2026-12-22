package com.faire.shop_integration.faire.brand.widget

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object FaireDirectShopifyWidgetSettingQueries {
    fun singleOrNullByBrandLinkToken(
        session: ReadSession,
        brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>,
    ): DbFaireDirectShopifyWidgetSetting? {
        return session.createYawnCriteria(DbFaireDirectShopifyWidgetSettingTable) { shopifyWidgetSetting ->
            addEq(shopifyWidgetSetting.brandLinkToken, brandLinkToken)
        }.uniqueResult()
    }
}
