package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType

internal object ListingQualityBrandFeatureExclusionQueries {
    fun isExcluded(
        session: ReadSession,
        brandToken: Token<BRAND>,
        featureType: BrandFeatureExclusionType,
    ): Boolean {
        return session.createYawnCriteria(DbListingQualityBrandFeatureExclusionTable) { exclusion ->
            addEq(exclusion.cid.brandToken, brandToken)
            addEq(exclusion.cid.featureType, featureType)
            addEq(exclusion.state, BrandFeatureExclusionState.ACTIVE)
        }.exists()
    }
}
