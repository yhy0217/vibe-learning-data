package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.common.PromotionalEventType
import com.faire.retailers.boards.MarketListRetailerBrandEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "market_list_retailer_brands")
internal class DbMarketListRetailerBrand : DbEntity, DbReplicatedEntity<MarketListRetailerBrandEvent> {
    @javax.persistence.Id
    override lateinit var id: Id<DbMarketListRetailerBrand>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var eventType: PromotionalEventType

    @Column(nullable = false)
    var deleted: Boolean = false

    override fun sync(event: MarketListRetailerBrandEvent) {
        brandToken = event.brandToken
        retailerToken = event.retailerToken
        eventType = event.eventType
        deleted = event.deleted
    }

    override fun initialize(session: WriteSession, event: MarketListRetailerBrandEvent) {
        id = Id.generate()
    }
}
