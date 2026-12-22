package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionToken
import com.faire.proto.data.BrandRelationship

interface FaireDirectNonExpiredByUserSessionAndBrandFetcher {
    fun singleNonExpiredByUserSessionAndBrand(
        userSessionToken: SessionToken?,
        brandToken: Token<BRAND>,
        reason: BrandRelationship.Reason,
    ): BrandRelationship?
}
