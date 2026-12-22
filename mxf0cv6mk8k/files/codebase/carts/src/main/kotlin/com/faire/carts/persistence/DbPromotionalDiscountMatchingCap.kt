package com.faire.carts.persistence

import com.faire.brand.promos.PromotionalDiscountMatchingCapEvent
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.promotional_events.PromotionalEventKey
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.settings.AudienceCriteria
import com.faire.proto.settings.PromotionalDiscountMatchingCap
import com.faire.proto.settings.PromotionalDiscountMatchingCap.ConfigurationType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "promotional_discount_matching_caps")
internal class DbPromotionalDiscountMatchingCap :
    DbReplicatedEntity<PromotionalDiscountMatchingCapEvent>,
    Wireable<PromotionalDiscountMatchingCap> {
    @javax.persistence.Id
    override lateinit var id: Id<DbPromotionalDiscountMatchingCap>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var promotionalEventType: PromotionalEventType

    @Column
    var promotionalEventKey: PromotionalEventKey? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var configurationType: ConfigurationType

    @Column
    @SerializeAsJson
    var brandAudienceCriteria: AudienceCriteria? = null

    @Column
    @SerializeAsJson
    var retailerAudienceCriteria: AudienceCriteria? = null

    @Column
    var discountMatchCapBps: Long = 0

    override fun toWire(wireAdapter: WireAdapter): PromotionalDiscountMatchingCap {
        return PromotionalDiscountMatchingCap(
            promotionalEventType = promotionalEventType,
            configurationType = configurationType,
            brandAudienceCriteria = brandAudienceCriteria,
            retailerAudienceCriteria = retailerAudienceCriteria,
            discountMatchCapBps = discountMatchCapBps,
            promotionalEventKey = promotionalEventKey?.eventKey,
        )
    }

    override fun sync(event: PromotionalDiscountMatchingCapEvent) {
        promotionalEventType = event.promotionalEventType
        configurationType = event.configurationType
        brandAudienceCriteria = event.brandAudienceCriteria
        retailerAudienceCriteria = event.retailerAudienceCriteria
        discountMatchCapBps = event.discountMatchCapBps
        promotionalEventKey = event.promotionalEventKey?.let { PromotionalEventKey(it) }
    }

    override fun initialize(session: WriteSession, event: PromotionalDiscountMatchingCapEvent) {
        id = Id.generate()
    }
}
