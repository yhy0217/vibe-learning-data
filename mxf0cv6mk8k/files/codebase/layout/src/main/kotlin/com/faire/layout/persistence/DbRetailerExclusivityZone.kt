package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.RetailerExclusivityZoneEvent
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EXCLUSIVITY)
@Entity
@Table(name = "retailer_exclusivity_zone")
internal class DbRetailerExclusivityZone internal constructor() :
    DbTimestampedEntity(), DbReplicatedEntity<RetailerExclusivityZoneEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbRetailerExclusivityZone>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var retailerToken: Token<RETAILER>

    @Column
    var resolution: Int = 0
        protected set

    @Column
    var layers: Int = 0
        protected set

    override fun sync(event: RetailerExclusivityZoneEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        resolution = event.resolution
        layers = event.layers
    }

    override fun initialize(session: WriteSession, event: RetailerExclusivityZoneEvent) {
        this.id = Id.generate()
    }
}
