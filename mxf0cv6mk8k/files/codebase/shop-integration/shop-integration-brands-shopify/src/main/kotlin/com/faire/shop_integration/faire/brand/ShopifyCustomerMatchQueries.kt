package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object ShopifyCustomerMatchQueries {
    fun findByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandLinkId: Id<DbBrandLink>,
    ): DbShopifyCustomerMatch? {
        return session.createYawnCriteria(DbShopifyCustomerMatchTable) { matches ->
            addEq(matches.retailer_token, retailerToken)
            addEq(matches.brand_link, brandLinkId)
        }.uniqueResult()
    }

    fun findShopifyIdByRetailerAndBrand(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandLinkId: Id<DbBrandLink>,
    ): Long? {
        return session.createYawnProjectedCriteria(DbShopifyCustomerMatchTable) { matches ->
            addEq(matches.retailer_token, retailerToken)
            addEq(matches.brand_link, brandLinkId)
            project(matches.shopify_id)
        }.uniqueResult()
    }
}
