package com.faire.layout.persistence

import com.faire.brand.crm.BrandPromoCollectionRetailerTargetsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_promo_collection_retailer_targets")
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class DbBrandPromoCollectionRetailerTarget :
    DbReplicatedEntity<BrandPromoCollectionRetailerTargetsEvent>,
    DbCompositeKeyEntity<DbBrandPromoCollectionRetailerTarget.BrandPromoCollectionRetailerTargetId, DbBrandPromoCollectionRetailerTarget> {

    @Embeddable
    internal data class BrandPromoCollectionRetailerTargetId(
        @Column(name = "brand_promo_collection_token", updatable = false, nullable = false)
        var brandPromoCollectionToken: Token<BRAND_PROMO_COLLECTION>,

        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,
    ) : CompositeId<DbBrandPromoCollectionRetailerTarget> {
        override val id: Id<DbBrandPromoCollectionRetailerTarget>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandPromoCollectionRetailerTargetId
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var usageCount: Int = 0

    @Column(nullable = false)
    var deleted: Boolean = false

    @Column(nullable = true)
    var expiresAt: DateTime? = null

    override fun sync(event: BrandPromoCollectionRetailerTargetsEvent) {
        usageCount = event.usageCount
        deleted = event.deleted
        expiresAt = event.expiresAt
    }

    override fun initialize(session: WriteSession, event: BrandPromoCollectionRetailerTargetsEvent) {
        cid = BrandPromoCollectionRetailerTargetId(
            brandPromoCollectionToken = event.brandPromoCollectionToken,
            retailerToken = event.retailerToken,
        )
    }
}
