package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.RetailerBrandVolumeBasedDiscountStatusEvent
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.yawn.YawnEntity
import javax.persistence.Column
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
    DbReplicatedEntity<RetailerBrandVolumeBasedDiscountStatusEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerBrandVolumeBasedDiscountStatus>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "retailer_token")
    lateinit var retailerToken: Token<RETAILER>

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>

    @Column
    var year: Int = 0
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var tier: VolumeBasedDiscountTierEnum
        protected set

    override fun sync(event: RetailerBrandVolumeBasedDiscountStatusEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        year = event.year
        tier = event.tier
    }

    override fun initialize(session: WriteSession, event: RetailerBrandVolumeBasedDiscountStatusEvent) {
        this.id = Id.generate()
    }
}
