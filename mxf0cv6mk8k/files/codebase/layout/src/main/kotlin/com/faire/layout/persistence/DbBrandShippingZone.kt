package com.faire.layout.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.FaireMoney
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.yawn.YawnEntity
import com.faire.yawn.query.YawnRestrictions.and
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.eqOrIsNull
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_shipping_zones")
@TagProductArea(ProductArea.SHIPPING)
@IdClass(DbBrandShippingZone.PrimaryKey::class)
internal class DbBrandShippingZone :
    DbEntity,
    DbExposedEntity<BRAND_SHIPPING_ZONE>,
    DbReplicatedEntity<BrandShippingZoneEvent>,
    Wireable<BrandShippingZone> {

    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandShippingZone> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_SHIPPING_ZONE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_SHIPPING_ZONE>

    @Transient
    override val id: Id<DbBrandShippingZone> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var deletedAt: DateTime? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brand: DbBrand

    @Column(name = "brand_token")
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var name: String? = null
        protected set

    @Column(name = "rates_json")
    @SerializeAsJson
    lateinit var shippingRateCard: ShippingRateCard

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "brand_shipping_zones_shipping_regions",
        joinColumns = [JoinColumn(name = "brand_shipping_zone_token")],
        inverseJoinColumns = [JoinColumn(name = "shipping_region_id")],
    )
    var shippingRegions: MutableSet<DbShippingRegion> = mutableSetOf()

    @Column
    var freeShippingThresholdCurrency: CurrencyUnit? = null

    @Column
    var freeShippingThresholdMinor: Long? = null

    val freeShippingThreshold: FaireMoney?
        get() {
            val currency = freeShippingThresholdCurrency
            val amountMinor = freeShippingThresholdMinor
            if (currency == null || amountMinor == null) {
                return null
            }
            return moneyOf(amountMinor, currency)
        }

    override fun toWire(wireAdapter: WireAdapter): BrandShippingZone {
        return BrandShippingZone(
            token = token.id,
            name = name,
            shippingRateCard = shippingRateCard,
            geographyShippingZone = BrandShippingZone.GeographyShippingZone(
                shippingRegions = shippingRegions.map { wireAdapter.toWire(it) },
            ),
            freeShippingInformation = freeShippingThreshold?.let {
                BrandShippingZone.FreeShippingInformation(minOrderAmount = it)
            },
        )
    }

    override fun sync(event: BrandShippingZoneEvent) {
        token = event.token
        name = event.name
        sourceVersion = event.version
        brandToken = event.brandToken
        shippingRateCard = event.shippingRateCard
        freeShippingThresholdCurrency = event.freeShippingThresholdCurrency
        freeShippingThresholdMinor = event.freeShippingThresholdMinor
        deletedAt = event.deletedAt
    }

    override fun syncChildEntities(session: WriteSession, event: BrandShippingZoneEvent) {
        if (event.shippingRegions.isEmpty()) {
            shippingRegions.clear()
            return
        }

        val dbShippingRegions = session.createYawnCriteria(DbShippingRegionTable) { regions ->
            addOr(
                *event.shippingRegions.map { key ->
                    and(
                        eq(regions.country, Country.fromIsoCode(key.country!!)!!),
                        eqOrIsNull(regions.stateOrProvince, key.stateOrProvince),
                    )
                }.toTypedArray(),
            )
        }.list()
        shippingRegions = dbShippingRegions.toMutableSet()
    }

    override fun initialize(session: WriteSession, event: BrandShippingZoneEvent) = Unit
}
