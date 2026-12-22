package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationBatchEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationState.STALE
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationBatch
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationBatch.ApplicationRule.APPLY_RECOMMENDED
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_listing_quality_recommendation_batches")
class DbCatalogProductListingQualityRecommendationBatch :
    DbTimestampedEntity(),
    DbExposedEntity<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>,
    Wireable<ProductListingQualityRecommendationBatch>,
    DbReplicatedEntity<ProductListingQualityRecommendationBatchEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductListingQualityRecommendationBatch>
        protected set

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION_BATCH>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0L

    @Column(name = "brand_token", updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var viewedAt: DateTime? = null
        protected set

    @Column
    var appliedAt: DateTime? = null
        protected set

    @Column
    var appliedByBrand: Boolean? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var applicationRule: ProductListingQualityRecommendationBatch.ApplicationRule = APPLY_RECOMMENDED
        protected set

    @Column
    var batchOperationToken: Token<BATCH_OPERATION>? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_listing_quality_recommendation_batch_token", referencedColumnName = "token")
    val recommendations = mutableListOf<DbCatalogProductListingQualityRecommendation>()

    override fun toWire(wireAdapter: WireAdapter): ProductListingQualityRecommendationBatch {
        // We should only be sending valid/not-stale recommendations to the client
        return ProductListingQualityRecommendationBatch(
            token = token.id,
            applicationRule = applicationRule,
            recommendations = recommendations
                .asSequence()
                .filterNot { it.state == STALE }
                .map { wireAdapter.toWire(it) }
                .toList(),
        )
    }

    override fun sync(event: ProductListingQualityRecommendationBatchEvent) {
        this.token = event.token
        this.brandToken = event.brandToken
        this.applicationRule = event.applicationRule
        this.viewedAt = event.viewedAt
        this.appliedAt = event.appliedAt
        this.appliedByBrand = event.appliedByBrand
        this.batchOperationToken = event.batchOperationToken
    }

    override fun initialize(session: WriteSession, event: ProductListingQualityRecommendationBatchEvent) {
        this.id = Id.generate()
    }
}
