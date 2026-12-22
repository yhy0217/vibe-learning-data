package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfoTable

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandLinkDefaultUserTokenQueries {
    fun findDefaultUserToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): DbBrandLinkDefaultUserInfo? {
        return session.createYawnCriteria(DbBrandLinkDefaultUserInfoTable) { userInfo ->
            addEq(userInfo.brandLinkId, brandLinkId)
        }.uniqueResult()
    }
}
