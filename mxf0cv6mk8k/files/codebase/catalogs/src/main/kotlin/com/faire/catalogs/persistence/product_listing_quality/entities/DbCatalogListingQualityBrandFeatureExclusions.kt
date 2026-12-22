package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ListingQualityBrandFeatureExclusionEvent
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * Replicated entity for listing quality brand feature exclusions from the backend monolith.
 */
@YawnEntity
@Entity
@Table(name = "listing_quality_brand_feature_exclusions")
class DbCatalogListingQualityBrandFeatureExclusions :
    DbReplicatedEntity<ListingQualityBrandFeatureExclusionEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogListingQualityBrandFeatureExclusions>
        protected set

    @Version
    @Column
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "feature_type")
    @Enumerated(EnumType.STRING)
    lateinit var featureType: BrandFeatureExclusionType
        protected set

    @Column(name = "state")
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandFeatureExclusionState
        protected set

    override fun sync(event: ListingQualityBrandFeatureExclusionEvent) {
        brandToken = event.brandToken
        featureType = event.featureType
        state = event.state
    }

    override fun initialize(session: WriteSession, event: ListingQualityBrandFeatureExclusionEvent) {
        id = Id.generate()
    }
}
