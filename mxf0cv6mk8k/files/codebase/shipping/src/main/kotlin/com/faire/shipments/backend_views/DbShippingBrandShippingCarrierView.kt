package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_CARRIER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.shipments.ShipmentCarrier
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

@EntityListeners(ReadOnlyEntity::class)
@YawnEntity
@Entity(name = "migrating_shipping_brand_shipping_carriers_view")
@Table(name = "brand_shipping_carriers")
@TagProductArea(ProductArea.SHIPPING)
class DbShippingBrandShippingCarrierView :
    DbBrandShippingCarrierReplicatedView,
    DbTimestampedEntity() {

    @Transient
    override val id: Id<DbShippingBrandShippingCarrierView> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var token: Token<BRAND_SHIPPING_CARRIER>

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    override lateinit var shipmentCarrier: ShipmentCarrier

    @Column
    var deletedAt: DateTime? = null
}
