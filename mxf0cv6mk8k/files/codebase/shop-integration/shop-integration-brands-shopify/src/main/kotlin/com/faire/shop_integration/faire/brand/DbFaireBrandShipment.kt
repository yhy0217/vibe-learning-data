package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@Entity
@YawnEntity
@Table(name = "faire_brand_shipments")
internal class DbFaireBrandShipment() : DbExposedEntity<SHIPMENT>, DbTimestampedEntity() {
    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandShipment>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<SHIPMENT>
        protected set

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn
    lateinit var brandOrder: DbFaireBrandOrder
        protected set

    @Column
    var trackingCode: String? = null

    @Column
    var provider: String? = null

    @Column(nullable = false)
    var deleted: Boolean = false

    constructor(
        token: Token<SHIPMENT>,
        dbBrandOrder: DbFaireBrandOrder,
        trackingCode: String?,
        provider: String?,
    ) : this() {
        this.token = token
        this.brandOrder = dbBrandOrder
        this.trackingCode = trackingCode
        this.provider = provider
    }
}
