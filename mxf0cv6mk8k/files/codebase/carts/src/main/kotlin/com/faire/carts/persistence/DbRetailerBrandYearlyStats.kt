package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.RetailerBrandYearlyStatsEvent
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "retailer_brand_yearly_stats")
@Table(name = "retailer_brand_yearly_stats")
@TagProductArea(ProductArea.VOLUME_BASED_DISCOUNTS)
internal class DbRetailerBrandYearlyStats : DbReplicatedEntity<RetailerBrandYearlyStatsEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerBrandYearlyStats>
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
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        year = event.year
        retailerInstrumentTotalMinor = event.retailerInstrumentTotalMinor
        retailerGrossItemsMinor = event.retailerGrossItemsMinor
        retailerItemsTotalAfterItemLevelDiscountMinor = event.retailerItemsTotalAfterItemLevelDiscountMinor
    }

    override fun initialize(session: WriteSession, event: RetailerBrandYearlyStatsEvent) {
        this.id = Id.generate()
    }
}
