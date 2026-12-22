package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandVolumeBasedDiscountStatus.RetailerBrandVolumeBasedDiscountStatusId
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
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
@Table(name = "retailer_brand_volume_based_discount_status")
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class DbRetailerBrandVolumeBasedDiscountStatus :
    DbReplicatedEntity<RetailerBrandVolumeBasedDiscountStatusEvent>,
    DbCompositeKeyEntity<RetailerBrandVolumeBasedDiscountStatusId, DbRetailerBrandVolumeBasedDiscountStatus> {

    @Embeddable
    internal data class RetailerBrandVolumeBasedDiscountStatusId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,

        @Column
        var year: Int = 0,
    ) : CompositeId<DbRetailerBrandVolumeBasedDiscountStatus> {
        override val id: Id<DbRetailerBrandVolumeBasedDiscountStatus>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerBrandVolumeBasedDiscountStatusId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var tier: VolumeBasedDiscountTierEnum
        protected set

    override fun sync(event: RetailerBrandVolumeBasedDiscountStatusEvent) {
        sourceVersion = event.version
        tier = event.tier
    }

    override fun initialize(session: WriteSession, event: RetailerBrandVolumeBasedDiscountStatusEvent) {
        this.cid = RetailerBrandVolumeBasedDiscountStatusId(event.retailerToken, event.brandToken, event.year)
    }
}
