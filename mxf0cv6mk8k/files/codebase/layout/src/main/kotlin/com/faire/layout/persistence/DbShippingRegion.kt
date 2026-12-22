package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.StateOrProvince
import com.faire.shipments.ShippingRegionEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "shipping_regions")
@TagProductArea(ProductArea.SHIPPING)
internal class DbShippingRegion :
    DbEntity,
    DbReplicatedEntity<ShippingRegionEvent>,
    Wireable<ShippingRegion> {

    @javax.persistence.Id
    override lateinit var id: Id<DbShippingRegion>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var country: Country

    @Column
    @Enumerated(EnumType.STRING)
    var stateOrProvince: StateOrProvince? = null

    override fun toWire(wireAdapter: WireAdapter): ShippingRegion {
        return ShippingRegion(
            country = country.iso3166alpha3,
            stateOrProvince = stateOrProvince,
        )
    }

    override fun sync(event: ShippingRegionEvent) {
        sourceVersion = event.version
        country = event.country
        stateOrProvince = event.stateOrProvince
    }

    override fun initialize(session: WriteSession, event: ShippingRegionEvent) {
        id = Id.generate()
    }
}
