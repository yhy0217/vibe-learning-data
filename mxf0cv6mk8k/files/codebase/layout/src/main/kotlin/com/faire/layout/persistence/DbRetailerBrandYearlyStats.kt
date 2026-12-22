package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailerBrandYearlyStats.RetailerBrandYearlyStatsId
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "retailer_brand_yearly_stats")
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class DbRetailerBrandYearlyStats :
    DbReplicatedEntity<RetailerBrandYearlyStatsEvent>,
    DbCompositeKeyEntity<RetailerBrandYearlyStatsId, DbRetailerBrandYearlyStats> {

    @Embeddable
    internal data class RetailerBrandYearlyStatsId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,

        @Column
        var year: Int = 0,
    ) : CompositeId<DbRetailerBrandYearlyStats> {
        override val id: Id<DbRetailerBrandYearlyStats>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerBrandYearlyStatsId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var retailerInstrumentTotalMinor: Long = 0
        protected set

    @Column
    var retailerGrossItemsMinor: Long = 0
        protected set

    @Column
    var retailerItemsTotalAfterItemLevelDiscountMinor: Long = 0
        protected set

    override fun sync(event: RetailerBrandYearlyStatsEvent) {
        sourceVersion = event.version
        retailerInstrumentTotalMinor = event.retailerInstrumentTotalMinor
        retailerGrossItemsMinor = event.retailerGrossItemsMinor
        retailerItemsTotalAfterItemLevelDiscountMinor = event.retailerItemsTotalAfterItemLevelDiscountMinor
    }

    override fun initialize(session: WriteSession, event: RetailerBrandYearlyStatsEvent) {
        this.cid = RetailerBrandYearlyStatsId(event.retailerToken, event.brandToken, event.year)
    }
}
