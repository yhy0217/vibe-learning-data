package com.faire.shop_integration.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "faire_brand_shipping_zones")
@TagProductArea(ProductArea.SHIPPING)
@IdClass(DbFaireBrandShippingZone.PrimaryKey::class)
internal class DbFaireBrandShippingZone :
    DbEntity,
    DbExposedEntity<BRAND_SHIPPING_ZONE>,
    DbReplicatedEntity<BrandShippingZoneEvent> {

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbFaireBrandShippingZone> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_SHIPPING_ZONE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_SHIPPING_ZONE>

    @Transient
    override val id: Id<DbFaireBrandShippingZone> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var deletedAt: DateTime? = null

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "rates_json")
    @SerializeAsJson
    lateinit var shippingRateCard: ShippingRateCard
        protected set

    override fun sync(event: BrandShippingZoneEvent) {
        token = event.token
        sourceVersion = event.version
        brandToken = event.brandToken
        shippingRateCard = event.shippingRateCard
        deletedAt = event.deletedAt
    }

    override fun syncChildEntities(session: WriteSession, event: BrandShippingZoneEvent) = Unit

    override fun initialize(session: WriteSession, event: BrandShippingZoneEvent) = Unit
}
