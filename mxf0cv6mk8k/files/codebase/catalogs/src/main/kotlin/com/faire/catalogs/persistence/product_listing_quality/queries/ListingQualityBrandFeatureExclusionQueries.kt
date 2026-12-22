package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityBrandFeatureExclusions
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityBrandFeatureExclusionsTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.yawn.query.YawnRestrictions
import kotlin.collections.map

object ListingQualityBrandFeatureExclusionQueries {
    data class BrandFeatureExclusionKey(
        val brandToken: Token<BRAND>,
        val featureType: BrandFeatureExclusionType,
    )

    fun exists(
        session: ReadSession,
        brandToken: Token<BRAND>,
        featureType: BrandFeatureExclusionType,
        state: BrandFeatureExclusionState = BrandFeatureExclusionState.ACTIVE,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogListingQualityBrandFeatureExclusionsTable) { brandExclusion ->
            addEq(brandExclusion.brandToken, brandToken)
            addEq(brandExclusion.featureType, featureType)
            addEq(brandExclusion.state, state)
        }.exists()
    }

    fun getOrNull(
        session: ReadSession,
        brandToken: Token<BRAND>,
        featureType: BrandFeatureExclusionType,
    ): DbCatalogListingQualityBrandFeatureExclusions? {
        return session.createYawnCriteria(DbCatalogListingQualityBrandFeatureExclusionsTable) { brandExclusion ->
            addEq(brandExclusion.brandToken, brandToken)
            addEq(brandExclusion.featureType, featureType)
        }.uniqueResult()
    }

    fun getAllByEntityKeys(
        session: ReadSession,
        entityKeys: Collection<BrandFeatureExclusionKey>,
    ): List<DbCatalogListingQualityBrandFeatureExclusions> {
        if (entityKeys.isEmpty()) return listOf()

        return session.createYawnCriteria(DbCatalogListingQualityBrandFeatureExclusionsTable) { brandExclusion ->
            val disjunction = entityKeys.map { key ->
                YawnRestrictions.and(
                    YawnRestrictions.eq(brandExclusion.brandToken, key.brandToken),
                    YawnRestrictions.eq(brandExclusion.featureType, key.featureType),
                )
            }
            add(YawnRestrictions.or(*disjunction.toTypedArray()))
        }.list()
    }
}
