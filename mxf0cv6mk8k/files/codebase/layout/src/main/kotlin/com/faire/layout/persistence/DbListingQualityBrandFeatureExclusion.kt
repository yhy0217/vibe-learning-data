package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ListingQualityBrandFeatureExclusionEvent
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "listing_quality_brand_feature_exclusions")
internal class DbListingQualityBrandFeatureExclusion :
    DbEntity,
    DbReplicatedEntity<ListingQualityBrandFeatureExclusionEvent>,
    DbCompositeKeyEntity<DbListingQualityBrandFeatureExclusion.BrandFeatureExclusionKey, DbListingQualityBrandFeatureExclusion> {
    @Embeddable
    internal data class BrandFeatureExclusionKey(
        @Column(nullable = false)
        var brandToken: Token<BRAND>,

        @Column(nullable = false)
        @Enumerated(EnumType.STRING)
        var featureType: BrandFeatureExclusionType,
    ) : CompositeId<DbListingQualityBrandFeatureExclusion> {
        override val id: Id<DbListingQualityBrandFeatureExclusion>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandFeatureExclusionKey
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: BrandFeatureExclusionState
        protected set

    override fun sync(event: ListingQualityBrandFeatureExclusionEvent) {
        sourceVersion = event.version
        state = event.state
    }

    override fun initialize(session: WriteSession, event: ListingQualityBrandFeatureExclusionEvent) {
        cid = BrandFeatureExclusionKey(brandToken = event.brandToken, featureType = event.featureType)
    }
}
